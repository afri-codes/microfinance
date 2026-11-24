package tz.com.microfinace.privacy.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.kyc.services.KycService;
import tz.com.microfinace.loans.services.LoanApplicationService;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.notification.services.NotificationService;
import tz.com.microfinace.privacy.dto.DsrDtos.*;
import tz.com.microfinace.privacy.entities.DataSubjectRequest;
import tz.com.microfinace.privacy.entities.DsrStatus;
import tz.com.microfinace.privacy.entities.DsrType;
import tz.com.microfinace.privacy.repositories.DataSubjectRequestRepository;
import tz.com.microfinace.savings.services.SavingsService;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Data subject requests (BP-49, FR-CMP-08): logged with the country's deadline, identity verified, then fulfilled:
 * an export of everything held (access, portability), consents withdrawn (objection), erasure where the law allows
 * it, or a recorded correction or decision review. Legal exceptions make a fulfilment PARTIAL, with the reasons.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DsrService {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pageable ALL = PageRequest.of(0, 500);

    private final DataSubjectRequestRepository repository;
    private final CustomerService customerService;
    private final KycService kycService;
    private final SavingsService savingsService;
    private final LoanService loanService;
    private final LoanApplicationService applicationService;
    private final NotificationService notificationService;
    private final ConsentService consentService;
    private final RetentionService retentionService;

    /** Country pack deadline (Tanzania: 30 days); overridden per deployment. */
    @Value("${privacy.dsr.deadline-days:30}")
    private int deadlineDays;

    @Transactional
    public DsrView create(CreateRequest r, AuthContext ctx) {
        UUID tenantId = ConsentService.requireTenant(ctx);
        customerService.getContact(tenantId, r.customerId());
        DataSubjectRequest d = new DataSubjectRequest();
        d.setTenantId(tenantId);
        d.setRequestNo(DocumentNumbers.next("DS", no -> repository.existsByTenantIdAndRequestNo(tenantId, no)));
        d.setCustomerId(r.customerId());
        d.setType(r.type());
        d.setStatus(DsrStatus.RECEIVED);
        d.setChannel(r.channel());
        d.setDetails(r.details());
        d.setDueDate(LocalDate.now().plusDays(deadlineDays));
        d.setCreatedBy(ctx.userId());
        return DsrView.of(repository.save(d));
    }

    /** Identity confirmed (BP-49 step 2); unverified requests are not fulfilled. */
    @Transactional
    public DsrView verify(UUID id, String method, AuthContext ctx) {
        DataSubjectRequest d = find(id, ctx);
        if (d.getStatus() != DsrStatus.RECEIVED) throw new AfriException("The request is " + d.getStatus(), ResponseEnum.VALIDATION_ERROR);
        d.setStatus(DsrStatus.VERIFIED);
        d.setVerifiedBy(ctx.userId());
        d.setVerifiedAt(LocalDateTime.now());
        d.setVerificationMethod(method.trim());
        return DsrView.of(repository.save(d));
    }

    @Transactional
    public Fulfilment fulfil(UUID id, String note, AuthContext ctx) {
        DataSubjectRequest d = find(id, ctx);
        if (d.getStatus() != DsrStatus.VERIFIED) {
            throw new AfriException(d.getStatus() == DsrStatus.RECEIVED ? "Verify the customer's identity first" : "The request is " + d.getStatus(),
                    ResponseEnum.VALIDATION_ERROR);
        }
        Map<String, Object> export = null;
        Map<String, Integer> erased = null;
        List<String> withdrawn = null;
        switch (d.getType()) {
            case ACCESS, PORTABILITY -> {
                export = export(d.getCustomerId(), ctx);
                d.setExportSha256(sha256(JSON.writeValueAsString(export)));
                complete(d, DsrStatus.COMPLETED, "Data package given to the customer (" + export.size() + " sections)", ctx);
            }
            case OBJECTION -> {
                withdrawn = consentService.withdrawAll(d.getTenantId(), d.getCustomerId(), "objection " + d.getRequestNo(), ctx.userId());
                complete(d, DsrStatus.COMPLETED, "Consents withdrawn: " + (withdrawn.isEmpty() ? "none were granted" : String.join(", ", withdrawn))
                        + ". Contractual messages (reminders, receipts) continue", ctx);
            }
            case ERASURE -> {
                RetentionService.Assessment a = retentionService.assess(d.getTenantId(), d.getCustomerId());
                if (a.allowed()) {
                    erased = retentionService.erase(d.getTenantId(), d.getCustomerId(), "data subject request " + d.getRequestNo(), ctx.userId());
                    complete(d, DsrStatus.COMPLETED, "Personal data erased (pseudonymised) " + erased, ctx);
                } else {
                    withdrawn = consentService.withdrawAll(d.getTenantId(), d.getCustomerId(), "erasure request " + d.getRequestNo(), ctx.userId());
                    complete(d, DsrStatus.PARTIAL, "Not erased: " + String.join("; ", a.reasons()) + ". Done instead: consents withdrawn ("
                            + (withdrawn.isEmpty() ? "none were granted" : String.join(", ", withdrawn))
                            + "); the retention purge erases the data once the relationship has ended and its retention period has passed", ctx);
                }
            }
            case CORRECTION, AUTOMATED_DECISION_REVIEW -> {
                if (note == null || note.isBlank()) {
                    throw new AfriException(d.getType() == DsrType.CORRECTION ? "Say what was corrected (and the change request)"
                            : "Record the human review and its outcome", ResponseEnum.VALIDATION_ERROR);
                }
                complete(d, DsrStatus.COMPLETED, note.trim(), ctx);
            }
        }
        log.info("Data subject request {} ({}) {}", d.getRequestNo(), d.getType(), d.getStatus());
        return new Fulfilment(DsrView.of(repository.save(d)), export, erased, withdrawn);
    }

    @Transactional
    public DsrView reject(UUID id, String reason, AuthContext ctx) {
        DataSubjectRequest d = find(id, ctx);
        if (d.getStatus() != DsrStatus.RECEIVED && d.getStatus() != DsrStatus.VERIFIED) {
            throw new AfriException("The request is " + d.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        complete(d, DsrStatus.REJECTED, reason.trim(), ctx);
        return DsrView.of(repository.save(d));
    }

    @Transactional(readOnly = true)
    public Page<DsrView> search(DsrStatus status, UUID customerId, Pageable pageable, AuthContext ctx) {
        return repository.search(ConsentService.requireTenant(ctx), status, customerId, pageable).map(DsrView::of);
    }

    @Transactional(readOnly = true)
    public List<DsrView> overdue(AuthContext ctx) {
        return repository.overdue(ConsentService.requireTenant(ctx), LocalDate.now()).stream().map(DsrView::of).toList();
    }

    @Transactional(readOnly = true)
    public DsrView get(UUID id, AuthContext ctx) {
        return DsrView.of(find(id, ctx));
    }

    /** Everything held about the customer, section by section, as the services show it to authorised staff (BP-49 step 3). */
    Map<String, Object> export(UUID customerId, AuthContext ctx) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("generatedAt", LocalDateTime.now().toString());
        out.put("customer", customerService.getCustomer(customerId, ctx));
        out.put("identity", customerService.getPii(customerId, ctx));
        out.put("kyc", kycService.getProfile(customerId, ctx));
        out.put("consents", consentService.history(customerId, ctx));
        out.put("savingsAccounts", savingsService.searchAccounts(customerId, null, null, ALL, ctx).getContent());
        out.put("loanApplications", applicationService.search(null, customerId, null, ALL, ctx).getContent());
        out.put("loans", loanService.search(null, customerId, null, ALL, ctx).getContent());
        out.put("messages", notificationService.getMessages(customerId, null, ALL, ctx).getContent());
        out.put("privacyRequests", repository.search(ctx.tenantId(), null, customerId, ALL).map(DsrView::of).getContent());
        return out;
    }

    private void complete(DataSubjectRequest d, DsrStatus status, String outcome, AuthContext ctx) {
        d.setStatus(status);
        d.setOutcome(outcome.length() > 2000 ? outcome.substring(0, 2000) : outcome);
        d.setCompletedBy(ctx.userId());
        d.setCompletedAt(LocalDateTime.now());
    }

    private DataSubjectRequest find(UUID id, AuthContext ctx) {
        return repository.findByIdAndTenantId(id, ConsentService.requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Request not found", ResponseEnum.NOT_FOUND));
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
