package tz.com.microfinace.keySecrets.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tz.com.microfinace.auth.entities.UserMfa;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Brings stored personal data in line with field encryption (BP-52). At startup, values written before encryption are
 * encrypted (backfill); after a key rotation, a tenant's values are re-encrypted with the new key so the old one can
 * eventually be destroyed. Works in pages of 200, each in its own transaction.
 */
@Slf4j
@Component
@Order(10)
@RequiredArgsConstructor
public class FieldEncryptionMaintenance implements ApplicationRunner {
    static final int PAGE = 200;

    /** An entity with personal data: which rows still hold plaintext, and how to select one tenant's rows. */
    record Target(String entity, String plaintextWhere, String tenantWhere) {
    }

    static final List<Target> TARGETS = List.of(
            new Target("Customer", "e.legacyIdNumber is not null or e.legacyPhone is not null or e.legacyEmail is not null"
                    + " or e.legacyDateOfBirth is not null or e.legacyFirstName is not null or e.legacyMiddleName is not null or e.legacyLastName is not null"
                    + " or e.legacyBusinessName is not null or e.legacyDisplayName is not null", "e.tenantId = :t"),
            new Target("CustomerAddress", "e.legacyLine is not null or e.legacyLatitude is not null or e.legacyLongitude is not null", "e.customer.tenantId = :t"),
            new Target("CustomerContact", "e.legacyPhone is not null", "e.customer.tenantId = :t"),
            new Target("CustomerChangeRequest", "e.legacyNewIdNumber is not null or e.legacyNewPhone is not null"
                    + " or e.legacyNewDateOfBirth is not null", "e.tenantId = :t"),
            new Target("KycDocument", "e.legacyDocumentNumber is not null", "e.profile.tenantId = :t"),
            new Target("SavingsAccount", "e.legacyNomineePhone is not null", "e.tenantId = :t"),
            new Target("LoanApplication", "e.id in (select x.id from LoanApplication x join x.guarantors g"
                    + " where g.legacyPhone is not null or g.legacyIdNumber is not null)", "e.tenantId = :t"),
            new Target("PaymentCollection", "e.legacyPhone is not null", "e.tenantId = :t"),
            new Target("NotificationMessage", "e.legacyRecipient is not null or e.legacyBody is not null", "e.tenantId = :t"));

    private final PlatformTransactionManager transactionManager;
    private final JdbcTemplate jdbcTemplate;
    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public void run(ApplicationArguments args) {
        if (FieldCrypto.get() == null) return;
        Map<String, Integer> done = new LinkedHashMap<>();
        for (Target t : TARGETS) {
            int total = 0, page;
            do {
                page = tx().execute(s -> {
                    List<PersonalDataHolder> rows = entityManager.createQuery("select e from " + t.entity() + " e where " + t.plaintextWhere(),
                            PersonalDataHolder.class).setMaxResults(PAGE).getResultList();
                    rows.forEach(PersonalDataHolder::encryptPersonalData);
                    return rows.size();
                });
                total += page;
            } while (page == PAGE);
            if (total > 0) done.put(t.entity(), total);
        }
        int secrets = tx().execute(s -> {
            List<UserMfa> rows = entityManager.createQuery("select m from UserMfa m where m.legacyTotpSecret is not null"
                    + " or m.legacyPendingSecret is not null", UserMfa.class).getResultList();
            rows.forEach(UserMfa::encryptSecrets);
            return rows.size();
        });
        if (secrets > 0) done.put("UserMfa", secrets);
        // enrolment secrets of sign-ins started before encryption: those sign-ins simply start again
        Integer old = jdbcTemplate.queryForObject("select count(*) from information_schema.columns where table_name = 'mfa_challenges'"
                + " and column_name = 'enroll_secret'", Integer.class);
        Integer cleared = old == null || old == 0 ? 0
                : tx().execute(s -> jdbcTemplate.update("update mfa_challenges set enroll_secret = null where enroll_secret is not null"));
        if (cleared != null && cleared > 0) done.put("MfaChallenge (cleared)", cleared);
        if (!done.isEmpty()) log.info("Field encryption backfill: {}", done);
    }

    /** Re-encrypts a tenant's personal data with its current key (after rotation); returns the rows done per entity. */
    public Map<String, Integer> reencrypt(UUID tenantId) {
        Map<String, Integer> done = new LinkedHashMap<>();
        for (Target t : TARGETS) {
            int total = 0, page, offset = 0;
            do {
                int from = offset;
                page = tx().execute(s -> {
                    List<PersonalDataHolder> rows = entityManager.createQuery("select e from " + t.entity() + " e where " + t.tenantWhere()
                            + " order by e.id", PersonalDataHolder.class).setParameter("t", tenantId).setFirstResult(from).setMaxResults(PAGE).getResultList();
                    rows.forEach(PersonalDataHolder::encryptPersonalData);
                    return rows.size();
                });
                total += page;
                offset += page;
            } while (page == PAGE);
            if (total > 0) done.put(t.entity(), total);
        }
        int secrets = tx().execute(s -> {
            List<UserMfa> rows = entityManager.createQuery("select m from UserMfa m where m.tenantId = :t", UserMfa.class)
                    .setParameter("t", tenantId).getResultList();
            rows.forEach(UserMfa::encryptSecrets);
            return rows.size();
        });
        if (secrets > 0) done.put("UserMfa", secrets);
        log.info("Re-encrypted the personal data of tenant {}: {}", tenantId, done);
        return done;
    }

    private TransactionTemplate tx() {
        return new TransactionTemplate(transactionManager);
    }
}
