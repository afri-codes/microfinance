package tz.com.microfinace.fraud.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.customer.entities.Customer;
import tz.com.microfinace.fraud.entities.FraudAlert;
import tz.com.microfinace.fraud.entities.FraudCase;
import tz.com.microfinace.fraud.entities.FraudSettings;
import tz.com.microfinace.loans.services.DisbursementFraudCheck;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Ghost-loan checks at the payout (BP-39): an open case freezing the customer stops it; otherwise the insider signals
 * are scored (approver or authoriser is the customer's own officer, no GPS field visit where the field app is used, a
 * phone shared by many customers, a blacklisted ID or phone). Enough for an alert raises one; enough to freeze opens a
 * case and stops the payout. In its own transaction: the alert and case stay when the payout is refused.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FraudGate implements DisbursementFraudCheck {
    static final int OWN_PORTFOLIO = 50, NO_FIELD_VISIT = 30, SHARED_PHONE = 30, BLACKLISTED = 100;

    private final FraudAlerts alerts;
    private final FraudCases cases;
    private final Blacklist blacklist;
    @PersistenceContext
    private EntityManager entityManager;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String check(UUID tenantId, UUID applicationId, String applicationNo, UUID customerId, UUID officerId, UUID decidedBy, UUID authorisedBy,
                        BigDecimal amount, String currency) {
        Optional<FraudCase> frozen = cases.freezing(tenantId, customerId);
        if (frozen.isPresent()) return "The payout is frozen while fraud case " + frozen.get().getCaseNo() + " is open";
        Customer c = entityManager.createQuery("select c from Customer c where c.tenantId = :t and c.id = :id", Customer.class)
                .setParameter("t", tenantId).setParameter("id", customerId).getResultStream().findFirst().orElse(null);
        if (c == null) return null;
        FraudSettings s = alerts.settings(tenantId);
        Map<String, Integer> signals = new LinkedHashMap<>();
        Map<String, Object> evidence = new LinkedHashMap<>();
        Set<UUID> relationship = new HashSet<>();
        if (c.getOfficerId() != null) relationship.add(c.getOfficerId());
        if (officerId != null) relationship.add(officerId);
        if (decidedBy != null && relationship.contains(decidedBy) || authorisedBy != null && relationship.contains(authorisedBy)) {
            signals.put("OWN_PORTFOLIO", OWN_PORTFOLIO);
            evidence.put("officer", c.getOfficerId());
            evidence.put("approvedBy", decidedBy);
            evidence.put("authorisedBy", authorisedBy);
        }
        if (usesFieldApp(tenantId)) {
            long visits = entityManager.createQuery("select count(v) from FieldVisit v where v.tenantId = :t and v.customerId = :c and v.inLat is not null "
                    + "and v.checkInAt >= :s", Long.class).setParameter("t", tenantId).setParameter("c", customerId)
                    .setParameter("s", LocalDateTime.now().minusDays(s.getVisitWindowDays())).getSingleResult();
            if (visits == 0) {
                signals.put("NO_FIELD_VISIT", NO_FIELD_VISIT);
                evidence.put("visitWindowDays", s.getVisitWindowDays());
            }
        }
        if (c.getPhoneIndex() != null) {
            long sharing = entityManager.createQuery("select count(x) from Customer x where x.tenantId = :t and x.phoneIndex = :p "
                    + "and x.status <> tz.com.microfinace.customer.entities.CustomerStatus.CLOSED", Long.class).setParameter("t", tenantId)
                    .setParameter("p", c.getPhoneIndex()).getSingleResult();
            if (sharing >= s.getSharedPhoneAlert()) {
                signals.put("SHARED_PHONE", SHARED_PHONE);
                evidence.put("customersOnThePhone", sharing);
            }
        }
        if (blacklist.listed(tenantId, c.getIdNumberIndex(), c.getPhoneIndex())) signals.put("BLACKLISTED", BLACKLISTED);
        int score = Math.min(100, signals.values().stream().mapToInt(Integer::intValue).sum());
        if (score < s.getAlertScore()) return null;
        evidence.put("signals", signals);
        evidence.put("amount", amount + " " + currency);
        boolean freeze = score >= s.getFreezeScore();
        FraudAlert a = alerts.raise(new FraudAlerts.Signal(tenantId, FraudAlert.Type.GHOST_LOAN, "GHOST_LOAN_SIGNALS", FraudAlert.Subject.APPLICATION, applicationId,
                applicationNo + " (" + c.getCustomerNo() + " " + c.getDisplayName() + ")", score, applicationNo + ": " + String.join(", ", signals.keySet())
                + (freeze ? "; payout frozen" : ""), evidence, "GHOST_LOAN:" + applicationId));
        if (a.getCaseId() != null) {
            // already investigated: a cleared case lets it go, a confirmed one does not (an open one froze it above)
            FraudCase done = cases.find(tenantId, a.getCaseId());
            if (done.getStatus() == FraudCase.Status.CLOSED && done.getOutcome() == FraudCase.Outcome.CONFIRMED_FRAUD) {
                return "The payout is refused: fraud was confirmed in case " + done.getCaseNo();
            }
            return null;
        }
        if (!freeze) return null;
        FraudCase fc = cases.openForFreeze(tenantId, a, List.of(new FraudCases.SubjectRef(FraudAlert.Subject.CUSTOMER, customerId, c.getCustomerNo() + " " + c.getDisplayName()),
                new FraudCases.SubjectRef(FraudAlert.Subject.APPLICATION, applicationId, applicationNo),
                new FraudCases.SubjectRef(FraudAlert.Subject.OFFICER, c.getOfficerId() != null ? c.getOfficerId() : officerId, "officer " + (c.getOfficerId() != null ? c.getOfficerId() : officerId))));
        log.warn("Payout of {} frozen by fraud case {} (score {}: {})", applicationNo, fc.getCaseNo(), score, signals.keySet());
        return "The payout is frozen for a fraud review (case " + fc.getCaseNo() + ")";
    }

    /** The institution's officers record visits with the field app (an active device). */
    boolean usesFieldApp(UUID tenantId) {
        return entityManager.createQuery("select count(d) from FieldDevice d where d.tenantId = :t and d.status = tz.com.microfinace.fieldApp.entities.FieldDevice.Status.ACTIVE",
                Long.class).setParameter("t", tenantId).getSingleResult() > 0;
    }
}
