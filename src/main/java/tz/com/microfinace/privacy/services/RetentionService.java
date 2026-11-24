package tz.com.microfinace.privacy.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.privacy.entities.*;
import tz.com.microfinace.privacy.repositories.LegalHoldRepository;
import tz.com.microfinace.privacy.repositories.PurgeRunRepository;
import tz.com.microfinace.privacy.repositories.RetentionRuleRepository;
import tz.com.microfinace.savings.services.SavingsDirectory;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Retention, legal holds and erasure (BP-50, FR-CMP-09). Each record type is kept for the country pack's period from its
 * trigger event; a monthly purge erases (pseudonymises) what has expired unless a legal hold stops it, and keeps a
 * report. Whole-institution data is crypto-shredded by destroying its keys at exit (BP-52).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RetentionService {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Country pack defaults (Tanzania); an institution may keep records longer, never shorter, than the customer-record minimum. */
    static final Map<RecordType, Integer> DEFAULT_MONTHS = Map.of(RecordType.CUSTOMER_RECORD, 120, RecordType.NOTIFICATION, 24);
    static final Map<RecordType, String> DEFAULT_REFERENCE = Map.of(
            RecordType.CUSTOMER_RECORD, "AML record keeping: at least 10 years after the relationship ends (country pack TZ; confirm with the DPO)",
            RecordType.NOTIFICATION, "SMS texts: 2 years after sending (country pack TZ)");

    private final RetentionRuleRepository ruleRepository;
    private final LegalHoldRepository holdRepository;
    private final PurgeRunRepository purgeRepository;
    private final CustomerService customerService;
    private final SavingsDirectory savingsDirectory;
    private final LoanPortfolio loanPortfolio;
    private final ConsentService consentService;
    private final PlatformTransactionManager transactionManager;
    @PersistenceContext
    private EntityManager entityManager;

    /** Whether a customer's personal data may be erased now, and if not, why. */
    public record Assessment(boolean allowed, List<String> reasons, LocalDate closedOn, LocalDate retainUntil) {
    }

    public record RuleView(RecordType recordType, int periodMonths, String legalReference, boolean institutionRule) {
    }

    // ---------------------------------------------------------------- rules

    @Transactional(readOnly = true)
    public List<RuleView> rules(AuthContext ctx) {
        UUID tenantId = ConsentService.requireTenant(ctx);
        return Arrays.stream(RecordType.values()).map(t -> ruleRepository.findByTenantIdAndRecordType(tenantId, t)
                .map(r -> new RuleView(t, r.getPeriodMonths(), r.getLegalReference(), true))
                .orElse(new RuleView(t, DEFAULT_MONTHS.get(t), DEFAULT_REFERENCE.get(t), false))).toList();
    }

    @Transactional
    public RuleView setRule(RecordType type, int months, String reference, AuthContext ctx) {
        UUID tenantId = ConsentService.requireTenant(ctx);
        if (type == RecordType.CUSTOMER_RECORD && months < DEFAULT_MONTHS.get(type)) {
            throw new AfriException("Customer records are kept at least " + DEFAULT_MONTHS.get(type) + " months (" + DEFAULT_REFERENCE.get(type) + ")",
                    ResponseEnum.VALIDATION_ERROR);
        }
        if (months < 1 || months > 600) throw new AfriException("Give 1 to 600 months", ResponseEnum.VALIDATION_ERROR);
        RetentionRule r = ruleRepository.findByTenantIdAndRecordType(tenantId, type).orElseGet(RetentionRule::new);
        r.setTenantId(tenantId);
        r.setRecordType(type);
        r.setPeriodMonths(months);
        r.setLegalReference(reference);
        if (r.getCreatedBy() == null) r.setCreatedBy(ctx.userId());
        ruleRepository.save(r);
        return new RuleView(type, months, reference, true);
    }

    int months(UUID tenantId, RecordType type) {
        return ruleRepository.findByTenantIdAndRecordType(tenantId, type).map(RetentionRule::getPeriodMonths).orElse(DEFAULT_MONTHS.get(type));
    }

    // ---------------------------------------------------------------- erasure

    @Transactional(readOnly = true)
    public Assessment assess(UUID tenantId, UUID customerId) {
        List<String> reasons = new ArrayList<>();
        int open = savingsDirectory.openAccountsOf(tenantId, customerId).size(), loans = loanPortfolio.activeLoansOf(tenantId, customerId).size();
        if (open > 0 || loans > 0) reasons.add("the relationship is active (" + open + " open account(s), " + loans + " running loan(s))");
        LocalDate closedOn = customerService.closedOn(tenantId, customerId);
        if (closedOn == null && open == 0 && loans == 0) reasons.add("the customer is not closed");
        LocalDate until = closedOn == null ? null : closedOn.plusMonths(months(tenantId, RecordType.CUSTOMER_RECORD));
        if (until != null && until.isAfter(LocalDate.now())) {
            reasons.add("records must be kept until " + until + " (" + DEFAULT_REFERENCE.get(RecordType.CUSTOMER_RECORD) + ")");
        }
        if (holdRepository.held(tenantId, customerId)) reasons.add("a legal hold is in place");
        return new Assessment(reasons.isEmpty(), reasons, closedOn, until);
    }

    /**
     * Erases the customer's personal data everywhere the data map lists it: the customer record (pseudonymised), KYC
     * document numbers, message texts, payer phones, savings nominees, pending identity changes; consents are withdrawn.
     */
    @Transactional
    public Map<String, Integer> erase(UUID tenantId, UUID customerId, String reason, UUID actorId) {
        Map<String, Integer> done = new LinkedHashMap<>();
        customerService.eraseCustomer(tenantId, customerId, reason, actorId);
        done.put("customer", 1);
        done.put("consentsWithdrawn", consentService.withdrawAll(tenantId, customerId, "erasure: " + reason, actorId).size());
        done.put("kycDocuments", update("update KycDocument d set d.documentNumberEnc = null, d.legacyDocumentNumber = null"
                + " where d.profile.customerId = :c and d.profile.tenantId = :t", tenantId, customerId));
        done.put("notifications", update("update NotificationMessage m set m.recipientEnc = null, m.legacyRecipient = null, m.bodyEnc = null,"
                + " m.legacyBody = null where m.customerId = :c and m.tenantId = :t", tenantId, customerId));
        done.put("paymentCollections", update("update PaymentCollection p set p.phoneEnc = null, p.legacyPhone = null"
                + " where p.customerId = :c and p.tenantId = :t", tenantId, customerId));
        done.put("savingsNominees", update("update SavingsAccount a set a.nomineeName = null, a.nomineePhoneEnc = null, a.legacyNomineePhone = null"
                + " where a.customerId = :c and a.tenantId = :t", tenantId, customerId));
        done.put("changeRequests", update("update CustomerChangeRequest r set r.newFirstName = null, r.newMiddleName = null, r.newLastName = null,"
                + " r.newBusinessName = null, r.newIdNumberEnc = null, r.legacyNewIdNumber = null, r.newPhoneEnc = null, r.legacyNewPhone = null,"
                + " r.newDateOfBirthEnc = null, r.legacyNewDateOfBirth = null where r.customerId = :c and r.tenantId = :t", tenantId, customerId));
        return done;
    }

    private int update(String jpql, UUID tenantId, UUID customerId) {
        return entityManager.createQuery(jpql).setParameter("t", tenantId).setParameter("c", customerId).executeUpdate();
    }

    // ---------------------------------------------------------------- legal holds

    @Transactional
    public LegalHold placeHold(LegalHold.Scope scope, UUID customerId, String reason, AuthContext ctx) {
        UUID tenantId = ConsentService.requireTenant(ctx);
        if (reason == null || reason.isBlank()) throw new AfriException("Give the reason (case, investigation, regulator request)", ResponseEnum.VALIDATION_ERROR);
        if (scope == LegalHold.Scope.CUSTOMER) {
            if (customerId == null) throw new AfriException("Name the customer", ResponseEnum.VALIDATION_ERROR);
            customerService.getContact(tenantId, customerId);
        }
        LegalHold h = new LegalHold();
        h.setTenantId(tenantId);
        h.setScopeType(scope);
        h.setScopeId(scope == LegalHold.Scope.CUSTOMER ? customerId : null);
        h.setReason(reason.trim());
        h.setReviewBy(LocalDate.now().plusMonths(3));
        h.setCreatedBy(ctx.userId());
        log.warn("Legal hold placed on {} {} by {}: {}", scope, customerId, ctx.userId(), reason);
        return holdRepository.save(h);
    }

    /** Released by someone other than whoever placed it. */
    @Transactional
    public LegalHold releaseHold(UUID holdId, String reason, AuthContext ctx) {
        UUID tenantId = ConsentService.requireTenant(ctx);
        LegalHold h = holdRepository.findByIdAndTenantId(holdId, tenantId).orElseThrow(() -> new AfriException("Hold not found", ResponseEnum.NOT_FOUND));
        if (!h.active()) throw new AfriException("The hold was already released", ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(h.getCreatedBy(), ctx.userId());
        if (reason == null || reason.isBlank()) throw new AfriException("Give the reason for releasing", ResponseEnum.VALIDATION_ERROR);
        h.setReleasedBy(ctx.userId());
        h.setReleasedAt(LocalDateTime.now());
        h.setReleaseReason(reason.trim());
        return holdRepository.save(h);
    }

    @Transactional(readOnly = true)
    public List<LegalHold> activeHolds(AuthContext ctx) {
        return holdRepository.findByTenantIdAndReleasedAtIsNullOrderByCreatedAtDesc(ConsentService.requireTenant(ctx));
    }

    // ---------------------------------------------------------------- purge

    /** Erases expired customer records and clears old message texts; dry run reports without changing anything. */
    public PurgeRun purge(UUID tenantId, boolean dryRun, UUID actorId) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        List<Map<String, Object>> details = new ArrayList<>();
        int erased = 0, held = 0;
        for (UUID customerId : customerService.closedNotErased(tenantId)) {
            Assessment a = tx.execute(s -> assess(tenantId, customerId));
            if (!a.allowed()) {
                held++;
                details.add(Map.of("customerId", customerId, "erased", false, "why", a.reasons()));
                continue;
            }
            if (!dryRun) tx.executeWithoutResult(s -> erase(tenantId, customerId, "retention period ended", actorId));
            erased++;
            details.add(Map.of("customerId", customerId, "erased", !dryRun));
        }
        LocalDateTime cutoff = LocalDate.now().minusMonths(months(tenantId, RecordType.NOTIFICATION)).atStartOfDay();
        Integer cleared = tx.execute(s -> dryRun
                ? entityManager.createQuery("select count(m) from NotificationMessage m where m.tenantId = :t and m.createdAt < :cut"
                        + " and (m.bodyEnc is not null or m.legacyBody is not null)", Long.class).setParameter("t", tenantId).setParameter("cut", cutoff)
                .getSingleResult().intValue()
                : entityManager.createQuery("update NotificationMessage m set m.recipientEnc = null, m.legacyRecipient = null, m.bodyEnc = null,"
                        + " m.legacyBody = null where m.tenantId = :t and m.createdAt < :cut and (m.bodyEnc is not null or m.legacyBody is not null)")
                .setParameter("t", tenantId).setParameter("cut", cutoff).executeUpdate());
        PurgeRun run = new PurgeRun();
        run.setTenantId(tenantId);
        run.setDryRun(dryRun);
        run.setCustomersErased(erased);
        run.setNotificationsCleared(cleared == null ? 0 : cleared);
        run.setHeldBack(held);
        run.setDetails(JSON.writeValueAsString(details));
        run.setCreatedBy(actorId);
        PurgeRun saved = tx.execute(s -> purgeRepository.save(run));
        log.info("Retention purge for tenant {} (dry run {}): {} erased, {} held back, {} message(s) cleared", tenantId, dryRun, erased, held, cleared);
        return saved;
    }

    @Transactional(readOnly = true)
    public List<PurgeRun> purgeRuns(AuthContext ctx) {
        return purgeRepository.findTop24ByTenantIdOrderByCreatedAtDesc(ConsentService.requireTenant(ctx));
    }

    /** Monthly (BP-50): every institution with customers; holds due for review are reported. */
    @Scheduled(cron = "${privacy.purge-cron:0 0 3 1 * *}")
    @SchedulerLock(name = "retentionPurge", lockAtMostFor = "PT6H")
    public void monthlyPurge() {
        List<UUID> tenants = new TransactionTemplate(transactionManager).execute(s -> entityManager
                .createQuery("select distinct c.tenantId from Customer c", UUID.class).getResultList());
        for (UUID tenantId : tenants) {
            try {
                purge(tenantId, false, null);
            } catch (RuntimeException e) {
                log.error("Retention purge failed for tenant {}: {}", tenantId, e.getMessage());
            }
        }
        holdRepository.findByReleasedAtIsNullAndReviewByBefore(LocalDate.now())
                .forEach(h -> log.warn("Legal hold {} of tenant {} is due for its quarterly review", h.getId(), h.getTenantId()));
    }
}
