package tz.com.microfinace.fraud.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.entities.Customer;
import tz.com.microfinace.customer.services.OnboardingScreen;
import tz.com.microfinace.customer.services.PhoneNumbers;
import tz.com.microfinace.fraud.entities.BlacklistEntry;
import tz.com.microfinace.fraud.entities.FraudAlert;
import tz.com.microfinace.fraud.entities.FraudSettings;
import tz.com.microfinace.fraud.repositories.BlacklistRepository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * The internal blacklist and the onboarding screen (BP-39 identity fraud). A blacklisted ID number or phone, or a phone
 * already used by many customers, stops onboarding and raises an alert; the officer is only told to refer the customer
 * to the risk officer (no tipping-off).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class Blacklist implements OnboardingScreen {
    static final String REFER = "This customer cannot be onboarded now; refer them to the risk officer";

    private final BlacklistRepository repository;
    private final FraudAlerts alerts;
    private final tz.com.microfinace.tenant.services.TenantService tenantService;
    @PersistenceContext
    private EntityManager entityManager;

    public record AddRequest(BlacklistEntry.Kind kind, String value, String reason) {
    }

    public record RemoveRequest(String reason) {
    }

    @Override
    @Transactional(readOnly = true)
    public void check(UUID tenantId, String idNumberIndex, String phoneIndex, String displayName, UUID actorId) {
        List<String> hits = new ArrayList<>();
        if (idNumberIndex != null && repository.findFirstByTenantIdAndKindAndValueIndexAndStatus(tenantId, BlacklistEntry.Kind.ID_NUMBER, idNumberIndex,
                BlacklistEntry.Status.ACTIVE).isPresent()) hits.add("ID number");
        if (phoneIndex != null && repository.findFirstByTenantIdAndKindAndValueIndexAndStatus(tenantId, BlacklistEntry.Kind.PHONE, phoneIndex,
                BlacklistEntry.Status.ACTIVE).isPresent()) hits.add("phone");
        if (!hits.isEmpty()) {
            alerts.raiseIndependently(new FraudAlerts.Signal(tenantId, FraudAlert.Type.IDENTITY, "BLACKLISTED_ONBOARDING", FraudAlert.Subject.USER, actorId,
                    "onboarding by " + actorId, 100, "Onboarding refused: the " + String.join(" and ", hits) + " of \"" + displayName + "\" is on the blacklist",
                    Map.of("name", String.valueOf(displayName), "matched", hits, "officer", String.valueOf(actorId)),
                    "BLACKLISTED_ONBOARDING:" + idNumberIndex + ":" + phoneIndex + ":" + LocalDate.now()));
            throw new AfriException(REFER, ResponseEnum.VALIDATION_ERROR);
        }
        if (phoneIndex == null) return;
        FraudSettings s = alerts.settings(tenantId);
        long sharing = entityManager.createQuery("select count(c) from Customer c where c.tenantId = :t and c.phoneIndex = :p "
                + "and c.status <> tz.com.microfinace.customer.entities.CustomerStatus.CLOSED", Long.class).setParameter("t", tenantId).setParameter("p", phoneIndex)
                .getSingleResult();
        if (sharing + 1 >= s.getSharedPhoneAlert()) {
            boolean block = sharing + 1 >= s.getSharedPhoneBlock();
            alerts.raiseIndependently(new FraudAlerts.Signal(tenantId, FraudAlert.Type.IDENTITY, "SHARED_PHONE_ONBOARDING", FraudAlert.Subject.USER, actorId,
                    "onboarding by " + actorId, block ? 80 : 40, "\"" + displayName + "\" gives a phone already used by " + sharing + " customer(s)" + (block ? "; onboarding refused" : ""),
                    Map.of("name", String.valueOf(displayName), "existingCustomers", sharing, "blocked", block), "SHARED_PHONE_ONBOARDING:" + phoneIndex + ":" + LocalDate.now()));
            if (block) throw new AfriException(REFER, ResponseEnum.VALIDATION_ERROR);
        }
    }

    @Transactional(readOnly = true)
    public List<BlacklistEntry> entries(AuthContext ctx) {
        return repository.findByTenantIdAndStatusOrderByCreatedAtDesc(FraudAlerts.requireTenant(ctx), BlacklistEntry.Status.ACTIVE);
    }

    @Transactional
    public BlacklistEntry add(AddRequest r, AuthContext ctx) {
        UUID tenantId = FraudAlerts.requireTenant(ctx);
        if (r == null || r.kind() == null || r.value() == null || r.value().isBlank() || r.reason() == null || r.reason().isBlank()) {
            throw new AfriException("Give the kind, the value and the reason", ResponseEnum.VALIDATION_ERROR);
        }
        String value = r.kind() == BlacklistEntry.Kind.PHONE ? PhoneNumbers.normalize(r.value().trim(), tenantService.getTenant(tenantId).getCountryCode()) : r.value().trim().toUpperCase(Locale.ROOT);
        BlacklistEntry e = put(tenantId, r.kind(), Customer.blindIndex(tenantId, r.kind() == BlacklistEntry.Kind.PHONE ? "phone" : "idNumber", value), mask(value),
                r.reason().trim(), null, ctx.userId());
        if (e == null) throw new AfriException("Already on the blacklist", ResponseEnum.VALIDATION_ERROR);
        return e;
    }

    /** The customer's ID number and phone (as their blind indexes); how many were added. */
    @Transactional
    public int addCustomer(UUID tenantId, UUID customerId, String reason, UUID caseId, UUID actorId) {
        Customer c = entityManager.createQuery("select c from Customer c where c.tenantId = :t and c.id = :id", Customer.class)
                .setParameter("t", tenantId).setParameter("id", customerId).getResultStream().findFirst().orElse(null);
        if (c == null) return 0;
        int n = 0;
        if (c.getIdNumberIndex() != null && put(tenantId, BlacklistEntry.Kind.ID_NUMBER, c.getIdNumberIndex(), mask(c.getIdNumber()), reason, caseId, actorId) != null) n++;
        if (c.getPhoneIndex() != null && put(tenantId, BlacklistEntry.Kind.PHONE, c.getPhoneIndex(), mask(c.getPhone()), reason, caseId, actorId) != null) n++;
        log.info("Customer {} blacklisted ({} entries) by {}: {}", c.getCustomerNo(), n, actorId, reason);
        return n;
    }

    @Transactional(readOnly = true)
    public boolean listed(UUID tenantId, String idNumberIndex, String phoneIndex) {
        return idNumberIndex != null && repository.findFirstByTenantIdAndKindAndValueIndexAndStatus(tenantId, BlacklistEntry.Kind.ID_NUMBER, idNumberIndex,
                BlacklistEntry.Status.ACTIVE).isPresent()
                || phoneIndex != null && repository.findFirstByTenantIdAndKindAndValueIndexAndStatus(tenantId, BlacklistEntry.Kind.PHONE, phoneIndex,
                BlacklistEntry.Status.ACTIVE).isPresent();
    }

    /** Only by someone other than who listed it. */
    @Transactional
    public BlacklistEntry remove(UUID id, RemoveRequest r, AuthContext ctx) {
        BlacklistEntry e = repository.findByIdAndTenantId(id, FraudAlerts.requireTenant(ctx)).filter(x -> x.getStatus() == BlacklistEntry.Status.ACTIVE)
                .orElseThrow(() -> new AfriException("Entry not found", ResponseEnum.NOT_FOUND));
        if (r == null || r.reason() == null || r.reason().isBlank()) throw new AfriException("Give the reason", ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(e.getCreatedBy(), ctx.userId());
        e.setStatus(BlacklistEntry.Status.REMOVED);
        e.setRemovedBy(ctx.userId());
        e.setRemovedAt(LocalDateTime.now());
        e.setRemovalReason(r.reason().trim());
        return repository.save(e);
    }

    private BlacklistEntry put(UUID tenantId, BlacklistEntry.Kind kind, String index, String label, String reason, UUID caseId, UUID actorId) {
        if (repository.findFirstByTenantIdAndKindAndValueIndexAndStatus(tenantId, kind, index, BlacklistEntry.Status.ACTIVE).isPresent()) return null;
        BlacklistEntry e = new BlacklistEntry();
        e.setTenantId(tenantId);
        e.setKind(kind);
        e.setValueIndex(index);
        e.setLabel(label);
        e.setReason(FraudAlerts.trim(reason, 500));
        e.setCaseId(caseId);
        e.setCreatedBy(actorId);
        return repository.save(e);
    }

    static String mask(String v) {
        if (v == null) return "?";
        if (v.length() <= 4) return "****";
        return v.substring(0, Math.min(4, v.length() - 3)) + "*".repeat(Math.max(1, v.length() - 7)) + v.substring(v.length() - 3);
    }
}
