package tz.com.microfinace.tax.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tz.com.microfinace.accounting.entities.JournalEntry;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.tax.entities.FiscalReceipt;
import tz.com.microfinace.tax.entities.TaxLine;
import tz.com.microfinace.tax.entities.TaxRule;
import tz.com.microfinace.tax.entities.TaxSettings;
import tz.com.microfinace.tax.repositories.FiscalReceiptRepository;
import tz.com.microfinace.tax.repositories.TaxLineRepository;
import tz.com.microfinace.tax.repositories.TaxSettingsRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Electronic receipts (BP-57): where the authority requires them, a posting that charges VAT or excise gets a numbered
 * receipt, sent after the posting commits and retried with back-off until the authority accepts it; a refusal waits for
 * finance to fix the settings and resubmit. The authority's reference and verification code are kept.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EInvoicing {
    private static final Set<TaxRule.TaxType> RECEIPTED = EnumSet.of(TaxRule.TaxType.VAT, TaxRule.TaxType.EXCISE);
    private static final int[] BACKOFF_MINUTES = {1, 5, 30, 120, 720};

    private final TaxSettingsRepository settingsRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.integration.services.ConnectionTester connectionTester;
    private final FiscalReceiptRepository receiptRepository;
    private final TaxLineRepository taxLineRepository;
    private final EInvoiceGateway gateway;
    private final PlatformTransactionManager transactionManager;

    public record SettingsRequest(String taxpayerId, String vatNumber, TaxSettings.Authority authority, String endpointUrl, String deviceId, Boolean eInvoicing) {
    }

    // ---------------------------------------------------------------- settings

    @Transactional(readOnly = true)
    public TaxSettings settings(AuthContext ctx) {
        UUID tenantId = TaxEngine.requireTenant(ctx);
        return settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            TaxSettings s = new TaxSettings();
            s.setTenantId(tenantId);
            return s;
        });
    }

    @Transactional
    public TaxSettings update(SettingsRequest r, AuthContext ctx) {
        UUID tenantId = TaxEngine.requireTenant(ctx);
        TaxSettings s = settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            TaxSettings x = new TaxSettings();
            x.setTenantId(tenantId);
            return x;
        });
        if (r == null) throw new AfriException("Give the settings", ResponseEnum.VALIDATION_ERROR);
        if (r.taxpayerId() != null) s.setTaxpayerId(r.taxpayerId().trim());
        if (r.vatNumber() != null) s.setVatNumber(r.vatNumber().isBlank() ? null : r.vatNumber().trim());
        if (r.authority() != null) s.setAuthority(r.authority());
        if (r.endpointUrl() != null) s.setEndpointUrl(r.endpointUrl().isBlank() ? null : r.endpointUrl().trim());
        if (r.deviceId() != null) s.setDeviceId(r.deviceId().trim());
        if (r.eInvoicing() != null) s.setEInvoicing(r.eInvoicing());
        if (s.isEInvoicing() && (s.getAuthority() == TaxSettings.Authority.NONE || blank(s.getEndpointUrl()) || blank(s.getTaxpayerId()) || blank(s.getDeviceId()))) {
            throw new AfriException("E-invoicing needs the authority, its endpoint, the taxpayer number and the registered device", ResponseEnum.VALIDATION_ERROR);
        }
        if (s.isEInvoicing() && connectionTester != null && !connectionTester.test(tenantId, "tax-authority", s.getEndpointUrl()).isOk()) {
            s.setEInvoicing(false); // BP-01 step 9: stays off until the authority's endpoint answers
        }
        log.info("Tax settings of tenant {} changed by {}: authority {}, e-invoicing {}, TIN {}", tenantId, ctx.userId(), s.getAuthority(), s.isEInvoicing(),
                s.getTaxpayerId());
        return settingsRepository.save(s);
    }

    // ---------------------------------------------------------------- receipts

    /** In the posting's transaction: a receipt for the indirect tax it charged, sent once the posting commits. */
    void receiptFor(JournalEntry entry, List<TaxLine> lines) {
        List<TaxLine> indirect = lines.stream().filter(l -> RECEIPTED.contains(l.getTaxType())).toList();
        if (indirect.isEmpty() || indirect.stream().map(TaxLine::getTaxAmount).reduce(BigDecimal.ZERO, BigDecimal::add).signum() <= 0) return; // reversals: credit notes are not sent yet
        TaxSettings s = settingsRepository.findForUpdateByTenantId(entry.getTenantId()).orElse(null);
        if (s == null || !s.isEInvoicing() || s.getAuthority() == TaxSettings.Authority.NONE) return;
        s.setReceiptSeq(s.getReceiptSeq() + 1);
        settingsRepository.save(s);
        FiscalReceipt r = new FiscalReceipt();
        r.setTenantId(entry.getTenantId());
        r.setJournalEntryId(entry.getId());
        r.setReceiptNo(String.format("%s-%08d", Optional.ofNullable(s.getDeviceId()).orElse("R"), s.getReceiptSeq()));
        r.setAuthority(s.getAuthority());
        r.setBusinessDate(entry.getBusinessDate());
        r.setCustomerId(indirect.get(0).getCustomerId());
        r.setCurrency(indirect.get(0).getCurrency());
        // one fee base per journal line, however many tax types it carries
        Map<Integer, BigDecimal> bases = new LinkedHashMap<>();
        indirect.forEach(l -> bases.putIfAbsent(l.getLineNo(), Optional.ofNullable(l.getTaxableAmount()).orElse(BigDecimal.ZERO)));
        r.setTaxableAmount(bases.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add));
        r.setTaxAmount(indirect.stream().map(TaxLine::getTaxAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
        receiptRepository.save(r);
        indirect.forEach(l -> l.setReceiptId(r.getId()));
        taxLineRepository.saveAll(indirect);
        UUID id = r.getId();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        sendInOwnTransaction(id);
                    } catch (RuntimeException ex) {
                        log.warn("Fiscal receipt {} not sent now; the retry job takes it: {}", id, ex.getMessage());
                    }
                }
            });
        }
    }

    @Scheduled(fixedDelayString = "${tax.receipts.retry-ms:60000}")
    @SchedulerLock(name = "fiscalReceipts", lockAtMostFor = "PT10M")
    public void retryDue() {
        for (UUID id : receiptRepository.due(LocalDateTime.now(), PageRequest.of(0, 200))) {
            try {
                sendInOwnTransaction(id);
            } catch (RuntimeException e) {
                log.warn("Fiscal receipt {} failed: {}", id, e.getMessage());
            }
        }
    }

    @Transactional(readOnly = true)
    public List<FiscalReceipt> receipts(LocalDate from, LocalDate to, AuthContext ctx) {
        LocalDate end = to == null ? LocalDate.now() : to;
        return receiptRepository.findByTenantIdAndBusinessDateBetweenOrderByBusinessDateDesc(TaxEngine.requireTenant(ctx), from == null ? end.minusDays(31) : from, end);
    }

    /** A refused or failing receipt, sent again now (after the settings were fixed). */
    public FiscalReceipt resubmit(UUID id, AuthContext ctx) {
        FiscalReceipt r = receiptRepository.findByIdAndTenantId(id, TaxEngine.requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Receipt not found", ResponseEnum.NOT_FOUND));
        if (r.getStatus() == FiscalReceipt.Status.ACCEPTED) throw new AfriException("The authority already accepted it", ResponseEnum.VALIDATION_ERROR);
        log.info("Fiscal receipt {} resubmitted by {}", r.getReceiptNo(), ctx.userId());
        sendInOwnTransaction(id);
        return receiptRepository.findById(id).orElseThrow();
    }

    void sendInOwnTransaction(UUID id) {
        TransactionTemplate t = new TransactionTemplate(transactionManager);
        t.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        t.executeWithoutResult(status -> {
            FiscalReceipt r = receiptRepository.findById(id).orElseThrow();
            if (r.getStatus() == FiscalReceipt.Status.ACCEPTED) return;
            TaxSettings s = settingsRepository.findByTenantId(r.getTenantId()).orElseThrow();
            EInvoiceGateway.Result res;
            try {
                res = gateway.submit(r.getTenantId(), s, payload(r, s));
            } catch (RuntimeException e) {
                res = new EInvoiceGateway.Result(false, false, null, null, null, e.getMessage());
            }
            r.setAttempts(r.getAttempts() + 1);
            if (res.accepted()) {
                r.setStatus(FiscalReceipt.Status.ACCEPTED);
                r.setAuthorityReference(res.reference());
                r.setVerificationCode(res.verificationCode());
                r.setVerificationUrl(res.verificationUrl());
                r.setAcceptedAt(LocalDateTime.now());
                r.setLastError(null);
                r.setNextAttemptAt(null);
            } else if (res.permanent()) {
                r.setStatus(FiscalReceipt.Status.REJECTED);
                r.setLastError(trim(res.error()));
                r.setNextAttemptAt(null);
                log.warn("Fiscal receipt {} rejected by {}: {}", r.getReceiptNo(), r.getAuthority(), res.error());
            } else {
                r.setStatus(FiscalReceipt.Status.FAILED);
                r.setLastError(trim(res.error()));
                r.setNextAttemptAt(LocalDateTime.now().plusMinutes(BACKOFF_MINUTES[Math.min(r.getAttempts() - 1, BACKOFF_MINUTES.length - 1)]));
            }
            receiptRepository.save(r);
        });
    }

    /** What the authority gets: the seller, the receipt and its taxed items; no customer personal data. */
    private Map<String, Object> payload(FiscalReceipt r, TaxSettings s) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (TaxLine l : taxLineRepository.findByJournalEntryId(r.getJournalEntryId())) {
            if (!RECEIPTED.contains(l.getTaxType())) continue;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("description", l.getEventType());
            item.put("taxType", l.getTaxType().name());
            item.put("taxable", l.getTaxableAmount());
            item.put("rate", l.getRate());
            item.put("tax", l.getTaxAmount());
            items.add(item);
        }
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("authority", r.getAuthority().name());
        p.put("receiptNo", r.getReceiptNo());
        p.put("date", r.getBusinessDate().toString());
        p.put("sellerTin", s.getTaxpayerId());
        p.put("sellerVat", s.getVatNumber());
        p.put("deviceId", s.getDeviceId());
        p.put("currency", r.getCurrency());
        p.put("items", items);
        p.put("taxable", r.getTaxableAmount());
        p.put("tax", r.getTaxAmount());
        p.put("total", r.getTaxableAmount().add(r.getTaxAmount()));
        return p;
    }

    private static String trim(String s) {
        return s == null ? null : s.length() > 500 ? s.substring(0, 500) : s;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
