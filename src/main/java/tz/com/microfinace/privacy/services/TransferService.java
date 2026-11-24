package tz.com.microfinace.privacy.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.audit.services.AuditWriter;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.privacy.dto.TransferDtos.ApproveDto;
import tz.com.microfinace.privacy.dto.TransferDtos.TransferRequestDto;
import tz.com.microfinace.privacy.entities.TransferRequest;
import tz.com.microfinace.privacy.repositories.TransferRequestRepository;
import tz.com.microfinace.tenant.services.TenantService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The cross-border transfer register (BP-51, FR-CMP-10) and its enforcement (FR-TEN-13). */
@Slf4j
@Service
@RequiredArgsConstructor
public class TransferService implements TransferGate {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final TransferRequestRepository repository;
    private final TenantService tenantService;
    private final AuditWriter auditWriter;

    @Transactional
    public TransferRequest request(TransferRequestDto r, AuthContext ctx) {
        UUID tenantId = ConsentService.requireTenant(ctx);
        TransferRequest t = new TransferRequest();
        t.setTenantId(tenantId);
        t.setRequestNo(DocumentNumbers.next("TR", no -> repository.existsByTenantIdAndRequestNo(tenantId, no)));
        t.setRecipientCode(r.recipientCode());
        t.setRecipientName(r.recipientName().trim());
        t.setCountryCode(r.countryCode());
        t.setDataCategories(r.dataCategories().trim());
        t.setPurpose(r.purpose().trim());
        t.setFrequency(r.frequency());
        t.setLegalBasis(r.legalBasis());
        t.setStatus(TransferRequest.Status.REQUESTED);
        t.setCreatedBy(ctx.userId());
        return repository.save(t);
    }

    /** The DPO's decision, by someone other than the requester; approval records conditions, permit and expiry. */
    @Transactional
    public TransferRequest decide(UUID id, boolean approve, ApproveDto d, AuthContext ctx) {
        TransferRequest t = find(id, ctx);
        if (t.getStatus() != TransferRequest.Status.REQUESTED) throw new AfriException("The transfer is " + t.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(t.getCreatedBy(), ctx.userId());
        if (approve && (d == null || d.expiresOn() == null || !d.expiresOn().isAfter(LocalDate.now()))) {
            throw new AfriException("Give the date the approval expires (it is reviewed then)", ResponseEnum.VALIDATION_ERROR);
        }
        t.setStatus(approve ? TransferRequest.Status.APPROVED : TransferRequest.Status.REJECTED);
        if (d != null) {
            t.setPermitRef(d.permitRef());
            t.setConditions(d.conditions());
            t.setExpiresOn(d.expiresOn());
        }
        t.setDecidedBy(ctx.userId());
        t.setDecidedAt(LocalDateTime.now());
        return repository.save(t);
    }

    @Transactional
    public TransferRequest revoke(UUID id, AuthContext ctx) {
        TransferRequest t = find(id, ctx);
        if (t.getStatus() != TransferRequest.Status.APPROVED) throw new AfriException("Only an approved transfer can be revoked", ResponseEnum.VALIDATION_ERROR);
        t.setStatus(TransferRequest.Status.REVOKED);
        t.setDecidedBy(ctx.userId());
        t.setDecidedAt(LocalDateTime.now());
        return repository.save(t);
    }

    @Transactional(readOnly = true)
    public List<TransferRequest> register(AuthContext ctx) {
        return repository.findByTenantIdOrderByCreatedAtDesc(ConsentService.requireTenant(ctx));
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, noRollbackFor = AfriException.class)
    public void allow(UUID tenantId, String recipientCode, String countryCode, int records, String description) {
        String home = tenantService.getTenant(tenantId).getCountryCode();
        if (countryCode.equalsIgnoreCase(home)) return; // stays in the country: no transfer
        TransferRequest approved = repository.findByTenantIdAndRecipientCodeAndStatus(tenantId, recipientCode, TransferRequest.Status.APPROVED).stream()
                .filter(t -> t.getCountryCode().equalsIgnoreCase(countryCode) && t.getExpiresOn() != null && !t.getExpiresOn().isBefore(LocalDate.now()))
                .findFirst().orElse(null);
        if (approved == null) {
            auditWriter.write(new AuditWriter.Entry(tenantId, "RESIDENCY_VIOLATION_BLOCKED", "Transfer", recipientCode, null,
                    JSON.writeValueAsString(Map.of("country", countryCode, "records", records, "description", description))));
            log.warn("Transfer of {} record(s) to {} ({}) blocked for tenant {}: not approved in the transfer register", records, recipientCode, countryCode, tenantId);
            throw new AfriException("Sending data to " + recipientCode + " in " + countryCode + " needs an approved entry in the transfer register (BP-51)",
                    ResponseEnum.FORBIDDEN);
        }
        approved.setTransfersLogged(approved.getTransfersLogged() + 1);
        approved.setLastTransferAt(LocalDateTime.now());
        repository.save(approved);
        auditWriter.write(new AuditWriter.Entry(tenantId, "TRANSFER", "Transfer", approved.getRequestNo(), null,
                JSON.writeValueAsString(Map.of("recipient", recipientCode, "country", countryCode, "records", records, "description", description))));
    }

    private TransferRequest find(UUID id, AuthContext ctx) {
        return repository.findByIdAndTenantId(id, ConsentService.requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Transfer not found", ResponseEnum.NOT_FOUND));
    }
}
