package tz.com.microfinace.integration.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.integration.entities.BureauEnquiry;
import tz.com.microfinace.integration.entities.EnquiryStatus;
import tz.com.microfinace.integration.repositories.BureauEnquiryRepository;
import tz.com.microfinace.privacy.services.ConsentLedger;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Credit bureau enquiries for lending (BP-64 step 1), only with the customer's CREDIT_BUREAU consent (BP-48). A
 * recent successful report is reused while that consent stands; each enquiry, successful or not, is kept as evidence.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BureauService {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final CreditBureau bureau;
    private final BureauEnquiryRepository enquiryRepository;
    private final CustomerService customerService;
    private final ConsentLedger consentLedger;
    private final tz.com.microfinace.fxReference.services.FxRates fxRates;
    private final tz.com.microfinace.tenant.services.TenantService tenantService;

    /** The latest successful report no older than maxAgeDays, or a new enquiry (whose status says why when it failed). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public BureauEnquiry report(UUID tenantId, UUID customerId, UUID applicationId, int maxAgeDays, UUID actorId) {
        boolean consented = consentLedger.allows(tenantId, customerId, "CREDIT_BUREAU");
        BureauEnquiry recent = consented ? recent(tenantId, customerId, maxAgeDays).orElse(null) : null;
        if (recent != null) return recent;
        BureauEnquiry e = new BureauEnquiry();
        e.setTenantId(tenantId);
        e.setCustomerId(customerId);
        e.setApplicationId(applicationId);
        e.setProvider(bureau.provider());
        e.setCreatedBy(actorId);
        if (!bureau.configured()) {
            e.setStatus(EnquiryStatus.NOT_CONFIGURED);
            e.setError("no credit bureau is configured (integration.bureau.url)");
        } else if (!consented) {
            e.setStatus(EnquiryStatus.NO_CONSENT);
            e.setError("the customer has not consented to credit bureau checks");
        } else {
            try {
                CustomerKycView c = customerService.getForKyc(tenantId, customerId);
                CreditBureau.Report r = bureau.enquire(tenantId, new CreditBureau.Subject(c.idType() == null ? null : c.idType().name(), c.idNumber(),
                        c.displayName(), c.dateOfBirth(), c.phone()));
                String own = bureau.memberCode(tenantId);
                List<CreditBureau.Account> others = r.accounts().stream()
                        .filter(a -> "OPEN".equals(a.status()) && (own == null || !own.equalsIgnoreCase(a.memberCode()))).toList();
                Set<String> lenders = new HashSet<>();
                others.forEach(a -> lenders.add(a.memberCode().isBlank() ? a.lender() : a.memberCode()));
                e.setStatus(EnquiryStatus.OK);
                e.setReference(r.reference());
                e.setAccounts(JSON.writeValueAsString(r.accounts()));
                e.setOtherLenders(lenders.size());
                // in the institution's currency: a USD loan elsewhere counts at the day's rate
                String base = tenantService.getSettings(tenantId).getBaseCurrency();
                BigDecimal monthly = BigDecimal.ZERO;
                for (CreditBureau.Account a : others) {
                    if (a.monthlyInstalment() == null) continue;
                    boolean local = a.currency() == null || a.currency().isBlank() || base == null || a.currency().equalsIgnoreCase(base);
                    monthly = monthly.add(local ? a.monthlyInstalment()
                            : a.monthlyInstalment().multiply(fxRates.mid(java.time.LocalDate.now(), a.currency().toUpperCase(), base)));
                }
                e.setOtherMonthly(monthly.setScale(2, java.math.RoundingMode.HALF_UP));
                e.setWorstDpd(others.stream().mapToInt(CreditBureau.Account::daysPastDue).max().orElse(0)); // current arrears with other lenders
            } catch (RuntimeException ex) {
                e.setStatus(EnquiryStatus.FAILED);
                e.setError(ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage().length() > 480 ? ex.getMessage().substring(0, 480) : ex.getMessage());
                log.warn("Credit bureau enquiry for customer {} failed: {}", customerId, e.getError());
            }
        }
        return enquiryRepository.save(e);
    }

    /** A successful report on file no older than maxAgeDays, while the customer's consent stands; no new enquiry. */
    @Transactional(readOnly = true)
    public java.util.Optional<BureauEnquiry> recent(UUID tenantId, UUID customerId, int maxAgeDays) {
        if (!consentLedger.allows(tenantId, customerId, "CREDIT_BUREAU")) return java.util.Optional.empty();
        return enquiryRepository.findFirstByTenantIdAndCustomerIdAndStatusOrderByCreatedAtDesc(tenantId, customerId, EnquiryStatus.OK)
                .filter(e -> e.getCreatedAt() != null && e.getCreatedAt().isAfter(LocalDateTime.now().minusDays(maxAgeDays)));
    }

    @Transactional(readOnly = true)
    public List<BureauEnquiry> history(UUID tenantId, UUID customerId) {
        return enquiryRepository.findTop20ByTenantIdAndCustomerIdOrderByCreatedAtDesc(tenantId, customerId);
    }
}
