package tz.com.microfinace.openBanking.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.loans.dto.ApplicationRequest;
import tz.com.microfinace.loans.dto.ApplicationResponse;
import tz.com.microfinace.loans.services.LoanApplicationService;
import tz.com.microfinace.loans.services.LoanEvent;
import tz.com.microfinace.openBanking.repositories.ApiClientRepository;
import tz.com.microfinace.product.entities.RepaymentFrequency;

import java.math.BigDecimal;
import java.util.*;

/**
 * Embedded finance (API spec section 8, BP-69): a partner platform submits a loan application for a customer who
 * consented to origination:write. The application is a draft the institution's staff complete and decide as any other;
 * the partner reads its status and hears of the decision and the payout by webhook (application.decided, loan.disbursed).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmbeddedFinance {
    public static final String SCOPE = "origination:write";

    private final LoanApplicationService applications;
    private final ApiClientRepository clientRepository;
    private final Webhooks webhooks;
    @PersistenceContext
    private EntityManager entityManager;

    public record PartnerApplication(String productCode, BigDecimal amount, Integer tenure, RepaymentFrequency frequency, String purpose,
                                     BigDecimal monthlyIncome, BigDecimal monthlyExpenses, String partnerReference) {
    }

    @Transactional
    public Map<String, Object> submit(AuthorizationServer.Access access, PartnerApplication r) {
        if (r == null || r.productCode() == null || r.amount() == null || r.tenure() == null || r.frequency() == null || r.partnerReference() == null) {
            throw new AfriException("Give the product code, amount, tenure, frequency and your reference", ResponseEnum.VALIDATION_ERROR);
        }
        UUID tenantId = access.consent().getTenantId();
        UUID productId = entityManager.createQuery("select p.id from Product p where p.tenantId = :t and p.code = :c", UUID.class)
                .setParameter("t", tenantId).setParameter("c", r.productCode().trim().toUpperCase(Locale.ROOT)).getResultStream().findFirst()
                .orElseThrow(() -> new AfriException("Product " + r.productCode() + " not found", ResponseEnum.NOT_FOUND));
        ApplicationRequest req = new ApplicationRequest(access.consent().getCustomerId(), productId, null, r.amount(), r.tenure(), r.frequency(), null,
                r.purpose(), r.monthlyIncome(), r.monthlyExpenses(), null, List.of(), List.of(), List.of());
        ApplicationResponse a = applications.createForPartner(req, access.client().getClientId(), r.partnerReference(), partner(tenantId));
        return view(a);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> status(AuthorizationServer.Access access, UUID applicationId) {
        ApplicationResponse a = applications.get(applicationId, partner(access.consent().getTenantId()));
        if (!a.getCustomerId().equals(access.consent().getCustomerId()) || !access.client().getClientId().equals(a.getPartnerClientId())) {
            throw new AfriException("Application not found", ResponseEnum.NOT_FOUND);
        }
        return view(a);
    }

    /** Tells the partner of the decision and the payout of applications it submitted (after the commit, off the request). */
    @Async
    @TransactionalEventListener(fallbackExecution = true)
    public void on(LoanEvent e) {
        String type = switch (e.type()) {
            case LOAN_APPROVED, LOAN_REJECTED -> "application.decided";
            case LOAN_DISBURSED -> "loan.disbursed";
            default -> null;
        };
        if (type == null) return;
        String q = e.type() == LoanEvent.Type.LOAN_DISBURSED
                ? "select a.partnerClientId, a.partnerReference, a.id, a.applicationNo, a.decisionComment from LoanApplication a where a.loanId = :id"
                : "select a.partnerClientId, a.partnerReference, a.id, a.applicationNo, a.decisionComment from LoanApplication a where a.id = :id";
        // off the request thread there is no transaction: read the list (a result stream would already be closed)
        Object[] a = entityManager.createQuery(q, Object[].class).setParameter("id", e.id()).getResultList().stream().findFirst().orElse(null);
        if (a == null || a[0] == null) return;
        clientRepository.findByClientId((String) a[0]).ifPresent(client -> {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("applicationId", a[2].toString());
            data.put("applicationNo", a[3]);
            data.put("partnerReference", a[1]);
            if (e.type() == LoanEvent.Type.LOAN_DISBURSED) {
                data.put("loanNo", e.reference());
                data.put("amount", e.amount());
            } else {
                data.put("decision", e.type() == LoanEvent.Type.LOAN_APPROVED ? "APPROVED" : "REJECTED");
                if (e.type() == LoanEvent.Type.LOAN_REJECTED && a[4] != null) data.put("reasons", a[4]);
            }
            webhooks.send(client, type, data);
        });
    }

    private static Map<String, Object> view(ApplicationResponse a) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("applicationId", a.getId());
        out.put("applicationNo", a.getApplicationNo());
        out.put("partnerReference", a.getPartnerReference());
        out.put("status", a.getStatus());
        out.put("amount", a.getAmount());
        out.put("tenure", a.getTenure());
        out.put("instalment", a.getInstalmentAmount());
        out.put("totalPayable", a.getTotalPayable());
        out.put("apr", a.getApr());
        out.put("decidedAt", a.getDecidedAt());
        out.put("loanId", a.getLoanId());
        return out;
    }

    /** The partner acts inside the customer's institution, as no member of its staff. */
    private static AuthContext partner(UUID tenantId) {
        return new AuthContext(null, tenantId, null, "PARTNER");
    }
}
