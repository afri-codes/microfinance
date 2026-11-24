package tz.com.microfinace.fraud.services;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.fraud.entities.FraudAlert;
import tz.com.microfinace.fraud.entities.FraudScanState;
import tz.com.microfinace.fraud.entities.FraudSettings;
import tz.com.microfinace.fraud.repositories.FraudScanStateRepository;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The fraud detectors over the institution's own data (BP-39):
 * <ul>
 * <li>identity: phones shared by many customers;</li>
 * <li>collection: field cash not handed over, receipts out of sequence or repeated, collections far from the client,
 * handover shortages;</li>
 * <li>payment: the same incoming payment applied more than once;</li>
 * <li>admin abuse (every minute, from the audit trail): mass exports and personal-data views, changing one's own roles
 * or the permissions of one's own role, configuration changed outside working hours.</li>
 * </ul>
 * The nightly run covers the first three; any can be run now.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FraudScanner {
    private static final String AUDIT_SCAN = "audit";
    private static final Pattern RECEIPT_NO = Pattern.compile("(.*?)(\\d+)$");
    /** Changes to these are configuration: rules, limits, products, access. */
    static final Set<String> CONFIGURATION = Set.of("Role", "AccessChangeRequest", "Product", "ProductVersion", "GlAccount", "LoanSettings", "SavingsSettings",
            "CashSettings", "FieldSettings", "AmlSettings", "FraudSettings", "TaxRule", "TaxSettings", "RailSettings", "Scorecard", "GovernedModel", "ModelVersion",
            "BookSettings", "LendingRule", "TenantSettings", "FxSettings", "NotificationTemplate", "ApiClient", "UssdServiceCode");

    private final FraudAlerts alerts;
    private final FraudScanStateRepository stateRepository;
    private final TenantService tenantService;
    @PersistenceContext
    private EntityManager entityManager;

    public record ScanResult(String scan, int alerts) {
    }

    // ---------------------------------------------------------------- nightly

    @Scheduled(cron = "${fraud.scan-cron:0 40 3 * * *}")
    @SchedulerLock(name = "fraudNightly", lockAtMostFor = "PT1H")
    public void nightly() {
        for (UUID tenantId : entityManager.createQuery("select t.id from Tenant t where t.status = tz.com.microfinace.tenant.entities.TenantStatus.ACTIVE", UUID.class).getResultList()) {
            try {
                identity(tenantId);
                collections(tenantId);
                payments(tenantId);
            } catch (RuntimeException e) {
                log.error("Fraud scan of tenant {} failed", tenantId, e);
            }
        }
    }

    @Transactional
    public ScanResult identity(UUID tenantId) {
        FraudSettings s = alerts.settings(tenantId);
        int n = 0;
        List<Object[]> shared = entityManager.createQuery("select c.phoneIndex, count(c) from Customer c where c.tenantId = :t and c.phoneIndex is not null "
                        + "and c.status <> tz.com.microfinace.customer.entities.CustomerStatus.CLOSED group by c.phoneIndex having count(c) >= :n", Object[].class)
                .setParameter("t", tenantId).setParameter("n", (long) s.getSharedPhoneAlert()).getResultList();
        for (Object[] row : shared) {
            List<Object[]> members = entityManager.createQuery("select c from Customer c where c.tenantId = :t "
                    + "and c.phoneIndex = :p and c.status <> tz.com.microfinace.customer.entities.CustomerStatus.CLOSED order by c.customerNo", tz.com.microfinace.customer.entities.Customer.class)
                    .setParameter("t", tenantId).setParameter("p", row[0]).getResultList().stream() // names are encrypted: read through the entity
                    .map(c -> new Object[]{c.getId(), c.getCustomerNo(), c.getDisplayName(), c.getOfficerId()}).toList();
            long officers = members.stream().map(m -> m[3]).filter(Objects::nonNull).distinct().count();
            Object[] first = members.get(0);
            alerts.raise(new FraudAlerts.Signal(tenantId, FraudAlert.Type.IDENTITY, "SHARED_PHONE", FraudAlert.Subject.GROUP_OF_CUSTOMERS, (UUID) first[0],
                    members.size() + " customers on one phone", Math.min(100, 20 + 10 * members.size() + (officers == 1 ? 20 : 0)),
                    members.size() + " customers share one phone" + (officers == 1 ? ", all of one officer" : ""), Map.of("members", members(members), "officers", officers),
                    "SHARED_PHONE:" + row[0] + ":" + members.size()));
            n++;
        }
        return new ScanResult("identity", n);
    }

    @Transactional
    public ScanResult collections(UUID tenantId) {
        FraudSettings s = alerts.settings(tenantId);
        int n = 0;
        LocalDate today = LocalDate.now();
        // cash collected in the field and not handed over in time
        for (Object[] r : entityManager.createQuery("select e.officerId, e.currency, sum(e.amount), count(e), min(e.occurredAt) from FieldCashEntry e where e.tenantId = :t "
                        + "and e.handoverId is null and e.kind in (tz.com.microfinace.fieldApp.entities.FieldCashEntry.Kind.LOAN_COLLECTION, "
                        + "tz.com.microfinace.fieldApp.entities.FieldCashEntry.Kind.SAVINGS_COLLECTION) and e.occurredAt < :cut group by e.officerId, e.currency", Object[].class)
                .setParameter("t", tenantId).setParameter("cut", LocalDateTime.now().minusDays(s.getHandoverDays())).getResultList()) {
            alerts.raise(new FraudAlerts.Signal(tenantId, FraudAlert.Type.COLLECTION, "NOT_HANDED_OVER", FraudAlert.Subject.OFFICER, (UUID) r[0], "officer " + r[0],
                    60, r[3] + " field collection(s) of " + r[2] + " " + r[1] + " not handed over since " + ((LocalDateTime) r[4]).toLocalDate(),
                    Map.of("amount", r[2], "currency", r[1], "collections", r[3], "oldest", r[4].toString()), "NOT_HANDED_OVER:" + r[0] + ":" + r[1] + ":" + today));
            n++;
        }
        // receipt numbers per device: repeated or skipped
        Map<String, List<Object[]>> byDevice = new LinkedHashMap<>();
        for (Object[] r : entityManager.createQuery("select e.deviceId, e.receiptNo, e.officerId, e.occurredAt from FieldCashEntry e where e.tenantId = :t and e.receiptNo is not null "
                        + "and e.deviceId is not null and e.occurredAt >= :s order by e.deviceId, e.occurredAt", Object[].class)
                .setParameter("t", tenantId).setParameter("s", LocalDateTime.now().minusDays(30)).getResultList()) {
            byDevice.computeIfAbsent((String) r[0], k -> new ArrayList<>()).add(r);
        }
        for (Map.Entry<String, List<Object[]>> d : byDevice.entrySet()) {
            Map<String, Integer> seen = new HashMap<>();
            List<Long> numbers = new ArrayList<>();
            List<String> repeated = new ArrayList<>(), backwards = new ArrayList<>();
            long last = -1;
            for (Object[] r : d.getValue()) {
                String no = (String) r[1];
                if (seen.merge(no, 1, Integer::sum) == 2) repeated.add(no);
                Matcher m = RECEIPT_NO.matcher(no);
                if (!m.matches()) continue;
                long v = Long.parseLong(m.group(2));
                if (last >= 0 && v < last) backwards.add(no);
                last = Math.max(last, v);
                numbers.add(v);
            }
            Collections.sort(numbers);
            List<Long> gaps = new ArrayList<>();
            for (int i = 1; i < numbers.size(); i++) for (long g = numbers.get(i - 1) + 1; g < numbers.get(i) && gaps.size() < 20; g++) gaps.add(g);
            if (repeated.isEmpty() && backwards.isEmpty() && gaps.isEmpty()) continue;
            UUID officer = (UUID) d.getValue().get(0)[2];
            alerts.raise(new FraudAlerts.Signal(tenantId, FraudAlert.Type.COLLECTION, "RECEIPTS_OUT_OF_SEQUENCE", FraudAlert.Subject.OFFICER, officer, "device " + d.getKey(),
                    repeated.isEmpty() ? 40 : 70, "Device " + d.getKey() + ": " + repeated.size() + " repeated, " + backwards.size() + " out of order, " + gaps.size() + " missing receipt number(s)",
                    Map.of("device", d.getKey(), "repeated", repeated, "outOfOrder", backwards, "missing", gaps), "RECEIPTS:" + d.getKey() + ":" + today));
            n++;
        }
        // collections far from the client, again and again
        for (Object[] r : entityManager.createQuery("select a.officerId, count(a) from FieldAlert a where a.tenantId = :t and a.kind = "
                        + "tz.com.microfinace.fieldApp.entities.FieldAlert.Kind.FAR_FROM_CLIENT and a.alertDate >= :s group by a.officerId having count(a) >= :n", Object[].class)
                .setParameter("t", tenantId).setParameter("s", today.minusDays(30)).setParameter("n", (long) s.getFarCollections()).getResultList()) {
            alerts.raise(new FraudAlerts.Signal(tenantId, FraudAlert.Type.COLLECTION, "FAR_FROM_CLIENT_REPEATED", FraudAlert.Subject.OFFICER, (UUID) r[0], "officer " + r[0],
                    50, r[1] + " collections far from the client's location in 30 days", Map.of("count", r[1]), "FAR_FROM_CLIENT:" + r[0] + ":" + today.withDayOfMonth(1)));
            n++;
        }
        // handover shortages: the cash variance case against the officer
        for (Object[] r : entityManager.createQuery("select h.id, h.handoverNo, h.officerId, h.variance, h.currency, h.status from CashHandover h where h.tenantId = :t "
                        + "and h.variance < 0 and h.receivedAt >= :s", Object[].class)
                .setParameter("t", tenantId).setParameter("s", LocalDateTime.now().minusDays(30)).getResultList()) {
            alerts.raise(new FraudAlerts.Signal(tenantId, FraudAlert.Type.COLLECTION, "HANDOVER_SHORTAGE", FraudAlert.Subject.OFFICER, (UUID) r[2], "officer " + r[2],
                    ((BigDecimal) r[3]).negate().compareTo(BigDecimal.valueOf(100_000)) >= 0 ? 70 : 40, "Handover " + r[1] + " short by " + ((BigDecimal) r[3]).negate() + " " + r[4],
                    Map.of("handover", r[1], "variance", r[3], "status", r[5].toString()), "HANDOVER_SHORTAGE:" + r[0]));
            n++;
        }
        return new ScanResult("collections", n);
    }

    @Transactional
    public ScanResult payments(UUID tenantId) {
        int n = 0;
        // the same incoming transfer (payer, amount, reference, day) credited more than once
        for (Object[] r : entityManager.createQuery("select c.debtorAccount, c.amount, c.remittance, c.currency, count(c), min(c.createdAt) from InboundCredit c "
                        + "where c.tenantId = :t and c.createdAt >= :s and c.debtorAccount is not null group by c.debtorAccount, c.amount, c.remittance, c.currency, "
                        + "cast(c.createdAt as LocalDate) having count(c) > 1", Object[].class)
                .setParameter("t", tenantId).setParameter("s", LocalDateTime.now().minusDays(30)).getResultList()) {
            alerts.raise(new FraudAlerts.Signal(tenantId, FraudAlert.Type.PAYMENT, "DUPLICATE_PAYMENT", FraudAlert.Subject.PAYMENT, null, String.valueOf(r[0]),
                    60, r[4] + " transfers of " + r[1] + " " + r[3] + " from " + r[0] + " with reference " + r[2] + " on one day",
                    Map.of("payer", String.valueOf(r[0]), "amount", r[1], "reference", String.valueOf(r[2]), "count", r[4]),
                    "DUPLICATE_PAYMENT:" + r[0] + ":" + r[1] + ":" + r[2] + ":" + ((LocalDateTime) r[5]).toLocalDate()));
            n++;
        }
        // the same provider transaction behind more than one collection
        for (Object[] r : entityManager.createQuery("select p.transactionId, count(p), min(p.reference) from PaymentCollection p where p.tenantId = :t and p.transactionId is not null "
                        + "and p.createdAt >= :s group by p.transactionId having count(p) > 1", Object[].class)
                .setParameter("t", tenantId).setParameter("s", LocalDateTime.now().minusDays(30)).getResultList()) {
            alerts.raise(new FraudAlerts.Signal(tenantId, FraudAlert.Type.PAYMENT, "DUPLICATE_PROVIDER_REFERENCE", FraudAlert.Subject.PAYMENT, null, String.valueOf(r[0]),
                    70, "Provider transaction " + r[0] + " is behind " + r[1] + " collections", Map.of("transactionId", r[0], "count", r[1], "firstReference", String.valueOf(r[2])),
                    "DUPLICATE_PROVIDER_REFERENCE:" + r[0]));
            n++;
        }
        return new ScanResult("payments", n);
    }

    // ---------------------------------------------------------------- admin abuse, near real time

    @Scheduled(fixedDelayString = "${fraud.audit-scan-ms:60000}")
    @SchedulerLock(name = "fraudAuditScan", lockAtMostFor = "PT5M")
    @Transactional
    public ScanResult adminAbuse() {
        FraudScanState state = stateRepository.findById(AUDIT_SCAN).orElseGet(() -> {
            FraudScanState x = new FraudScanState();
            x.setName(AUDIT_SCAN);
            // start from now: history is not re-alerted
            Long max = entityManager.createQuery("select max(r.id) from AuditRecord r", Long.class).getSingleResult();
            x.setLastId(max == null ? 0 : max);
            return x;
        });
        List<Object[]> rows = entityManager.createQuery("select r.id, r.tenantId, r.occurredAt, r.actorId, r.action, r.entityType, r.entityId, r.newValue, r.operation "
                        + "from AuditRecord r where r.id > :after and r.tenantId is not null and r.actorId is not null and (r.action = 'EXPORT' or r.entityType in :config) order by r.id",
                Object[].class).setParameter("after", state.getLastId()).setParameter("config", CONFIGURATION).setMaxResults(5000).getResultList();
        int n = 0;
        Map<UUID, ZoneId> zones = new HashMap<>();
        Map<String, Integer> exportsSeen = new HashMap<>();
        for (Object[] r : rows) {
            UUID tenantId = (UUID) r[1], actor = (UUID) r[3];
            LocalDateTime at = (LocalDateTime) r[2];
            FraudSettings s = alerts.settings(tenantId);
            if ("EXPORT".equals(r[4])) {
                String key = tenantId + ":" + actor + ":" + at.truncatedTo(ChronoUnit.HOURS);
                if (exportsSeen.containsKey(key)) continue;
                long count = entityManager.createQuery("select count(x) from AuditRecord x where x.tenantId = :t and x.actorId = :a and x.action = 'EXPORT' and x.occurredAt > :s "
                        + "and x.occurredAt <= :e", Long.class).setParameter("t", tenantId).setParameter("a", actor).setParameter("s", at.minusHours(1)).setParameter("e", at)
                        .getSingleResult();
                if (count >= s.getExportThreshold()) {
                    exportsSeen.put(key, 1);
                    alerts.raise(new FraudAlerts.Signal(tenantId, FraudAlert.Type.ADMIN_ABUSE, "MASS_EXPORT", FraudAlert.Subject.USER, actor, "user " + actor,
                            count >= 5L * s.getExportThreshold() ? 90 : 60, count + " exports or personal-data views in an hour by one user", Map.of("count", count, "until", at.toString()),
                            "MASS_EXPORT:" + key));
                    n++;
                }
                continue;
            }
            String entity = (String) r[5];
            if ("AccessChangeRequest".equals(entity) && r[7] != null && selfEscalation(tenantId, actor, (String) r[7])) {
                alerts.raise(new FraudAlerts.Signal(tenantId, FraudAlert.Type.ADMIN_ABUSE, "SELF_ESCALATION", FraudAlert.Subject.USER, actor, "user " + actor, 80,
                        "A user asked for more access for themselves (their own roles, or the permissions of a role they hold)", Map.of("request", String.valueOf(r[6]), "at", at.toString()),
                        "SELF_ESCALATION:" + r[6]));
                n++;
            }
            ZoneId zone = zones.computeIfAbsent(tenantId, this::zone);
            ZonedDateTime local = at.atZone(ZoneId.systemDefault()).withZoneSameInstant(zone);
            if (local.getDayOfWeek() == DayOfWeek.SUNDAY || local.getHour() < s.getWorkStartHour() || local.getHour() >= s.getWorkEndHour()) {
                alerts.raise(new FraudAlerts.Signal(tenantId, FraudAlert.Type.ADMIN_ABUSE, "AFTER_HOURS_CONFIGURATION", FraudAlert.Subject.USER, actor, "user " + actor, 40,
                        "Configuration changed outside working hours (" + entity + " at " + local.toLocalTime().withNano(0) + " " + local.getDayOfWeek() + ")",
                        Map.of("entity", entity + ":" + r[6], "operation", String.valueOf(r[8]), "localTime", local.toString()),
                        "AFTER_HOURS:" + actor + ":" + local.toLocalDate()));
                n++;
            }
        }
        if (!rows.isEmpty()) state.setLastId((Long) rows.get(rows.size() - 1)[0]);
        stateRepository.save(state);
        return new ScanResult("admin-abuse", n);
    }

    /** The request names the requester as the user, or a role the requester holds. */
    private boolean selfEscalation(UUID tenantId, UUID actor, String newValue) {
        Map<String, Object> v;
        try {
            v = FraudAlerts.JSON.readValue(newValue, Map.class);
        } catch (RuntimeException e) {
            return false;
        }
        Object target = v.get("targetId"), type = v.get("changeType");
        if (target == null || type == null) return false;
        if ("USER_ROLES".equals(type)) return actor.toString().equals(target.toString());
        if ("ROLE_PERMISSIONS".equals(type)) {
            return entityManager.createQuery("select count(r) from User u join u.roles r where u.id = :u and r.id = :r", Long.class)
                    .setParameter("u", actor).setParameter("r", UUID.fromString(target.toString())).getSingleResult() > 0;
        }
        return false;
    }

    private ZoneId zone(UUID tenantId) {
        try {
            String tz = tenantService.getSettings(tenantId).getTimeZone();
            return tz == null ? ZoneId.of("Africa/Dar_es_Salaam") : ZoneId.of(tz);
        } catch (RuntimeException e) {
            return ZoneId.of("Africa/Dar_es_Salaam");
        }
    }

    static List<Map<String, Object>> members(List<Object[]> rows) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object[] m : rows) out.add(Map.of("id", m[0].toString(), "label", m[1] + " " + m[2]));
        return out;
    }
}
