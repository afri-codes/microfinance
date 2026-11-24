package tz.com.microfinace.fraud.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.entities.Customer;
import tz.com.microfinace.customer.services.PhoneNumbers;
import tz.com.microfinace.fraud.entities.FraudAlert;
import tz.com.microfinace.fraud.entities.FraudSettings;
import tz.com.microfinace.loans.entities.Guarantor;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Graph analytics over customers (BP-39, FR-CMP-03). Customers are linked when they share a phone, guarantee each
 * other, are paid out to the same account, or are paid for from the same account; linked groups are scored:
 * <ul>
 * <li>a mule ring: money in or out through one account for several customers;</li>
 * <li>ghost borrowers: one officer's customers, without field visits, defaulting on the first instalment;</li>
 * </ul>
 * and above the threshold raise an alert naming the members (the case then holds them all).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FraudGraph {
    private final FraudAlerts alerts;
    private final FraudGate gate;
    private final TenantService tenantService;
    @PersistenceContext
    private EntityManager entityManager;

    public record Edge(UUID a, UUID b, String kind, String via) {
    }

    public record Node(UUID id, String label, UUID officerId, boolean visited, int loans, int inArrears, boolean firstPaymentDefault, LocalDate since) {
    }

    /**
     * @param kind MULE_RING, GHOST_BORROWERS or LINKED_CUSTOMERS
     */
    public record Component(String kind, int score, List<Node> nodes, List<Edge> edges, Map<String, Object> metrics) {
    }

    public record RunResult(int customers, int edges, int components, int alerts, List<Component> top) {
    }

    @Scheduled(cron = "${fraud.graph-cron:0 10 4 * * *}")
    @SchedulerLock(name = "fraudGraph", lockAtMostFor = "PT1H")
    public void nightly() {
        for (UUID tenantId : entityManager.createQuery("select t.id from Tenant t where t.status = tz.com.microfinace.tenant.entities.TenantStatus.ACTIVE", UUID.class).getResultList()) {
            try {
                run(tenantId);
            } catch (RuntimeException e) {
                log.error("Fraud graph of tenant {} failed", tenantId, e);
            }
        }
    }

    @Transactional
    public RunResult run(AuthContext ctx) {
        return run(FraudAlerts.requireTenant(ctx));
    }

    @Transactional
    public RunResult run(UUID tenantId) {
        FraudSettings s = alerts.settings(tenantId);
        List<Edge> edges = edges(tenantId);
        List<Set<UUID>> groups = components(edges).stream().filter(g -> g.size() >= s.getRingMinSize()).toList();
        List<Component> scored = new ArrayList<>();
        int raised = 0;
        for (Set<UUID> g : groups) {
            Component c = score(tenantId, g, edges);
            scored.add(c);
            if (c.score() < s.getRingAlertScore()) continue;
            List<UUID> sorted = c.nodes().stream().map(Node::id).sorted().toList();
            alerts.raise(new FraudAlerts.Signal(tenantId, FraudAlert.Type.RING, c.kind(), FraudAlert.Subject.GROUP_OF_CUSTOMERS, sorted.get(0),
                    c.nodes().size() + " linked customers", c.score(), describe(c), Map.of("members", c.nodes().stream()
                    .map(n -> Map.of("id", n.id().toString(), "label", n.label())).toList(), "edges", c.edges().stream().map(e -> e.kind() + " " + e.via()).distinct().limit(50).toList(),
                    "metrics", c.metrics()), c.kind() + ":" + hash(sorted)));
            raised++;
        }
        scored.sort(Comparator.comparingInt(Component::score).reversed());
        long customers = edges.stream().flatMap(e -> java.util.stream.Stream.of(e.a(), e.b())).distinct().count();
        log.info("Fraud graph of tenant {}: {} linked customers, {} links, {} group(s) of {}+, {} alert(s)", tenantId, customers, edges.size(), groups.size(),
                s.getRingMinSize(), raised);
        return new RunResult((int) customers, edges.size(), groups.size(), raised, scored.stream().limit(10).toList());
    }

    /** The linked group a customer belongs to, for the investigator's graph view. */
    @Transactional(readOnly = true)
    public Component around(UUID customerId, AuthContext ctx) {
        UUID tenantId = FraudAlerts.requireTenant(ctx);
        List<Edge> edges = edges(tenantId);
        Set<UUID> group = components(edges).stream().filter(g -> g.contains(customerId)).findFirst().orElse(null);
        if (group == null) throw new AfriException("The customer shares no phone, guarantor or account with another customer", ResponseEnum.NOT_FOUND);
        return score(tenantId, group, edges);
    }

    // ---------------------------------------------------------------- links

    List<Edge> edges(UUID tenantId) {
        List<Edge> out = new ArrayList<>();
        // shared phone
        Map<String, List<UUID>> byPhone = new HashMap<>();
        Map<String, UUID> phoneToCustomer = new HashMap<>();
        for (Object[] r : entityManager.createQuery("select c.id, c.phoneIndex from Customer c where c.tenantId = :t and c.phoneIndex is not null "
                + "and c.status <> tz.com.microfinace.customer.entities.CustomerStatus.CLOSED", Object[].class).setParameter("t", tenantId).getResultList()) {
            byPhone.computeIfAbsent((String) r[1], k -> new ArrayList<>()).add((UUID) r[0]);
            phoneToCustomer.putIfAbsent((String) r[1], (UUID) r[0]);
        }
        byPhone.forEach((p, ids) -> star(out, ids, "SHARED_PHONE", "phone"));
        // guarantors: a customer, or someone whose phone is a customer's
        String country = country(tenantId);
        for (Object[] r : entityManager.createQuery("select a.customerId, g from LoanApplication a join a.guarantors g where a.tenantId = :t", Object[].class)
                .setParameter("t", tenantId).getResultList()) {
            UUID borrower = (UUID) r[0];
            Guarantor g = (Guarantor) r[1];
            UUID other = g.getCustomerId();
            if (other == null) {
                try {
                    String phone = PhoneNumbers.normalize(g.getPhone(), country);
                    other = phone == null ? null : phoneToCustomer.get(Customer.blindIndex(tenantId, "phone", phone));
                } catch (RuntimeException e) {
                    other = null; // an unreadable or malformed guarantor phone links nobody
                }
            }
            if (other != null && !other.equals(borrower)) out.add(new Edge(borrower, other, "GUARANTOR", g.getName()));
        }
        // paid out to the same account
        Map<String, List<UUID>> byPayee = new HashMap<>();
        for (Object[] r : entityManager.createQuery("select o.payeeAccount, o.customerId from PaymentOrder o where o.tenantId = :t and o.payeeAccount is not null "
                + "and o.customerId is not null", Object[].class).setParameter("t", tenantId).getResultList()) {
            List<UUID> l = byPayee.computeIfAbsent((String) r[0], k -> new ArrayList<>());
            if (!l.contains((UUID) r[1])) l.add((UUID) r[1]);
        }
        byPayee.forEach((acct, ids) -> star(out, ids, "SAME_PAYOUT_ACCOUNT", mask(acct)));
        // paid for from the same account
        Map<String, List<UUID>> byPayer = new HashMap<>();
        for (Object[] r : entityManager.createQuery("select c.debtorAccount, coalesce(l.customerId, s.customerId) from InboundCredit c left join Loan l on l.id = c.targetId "
                + "left join SavingsAccount s on s.id = c.targetId where c.tenantId = :t and c.debtorAccount is not null and c.targetId is not null", Object[].class)
                .setParameter("t", tenantId).getResultList()) {
            if (r[1] == null) continue;
            List<UUID> l = byPayer.computeIfAbsent((String) r[0], k -> new ArrayList<>());
            if (!l.contains((UUID) r[1])) l.add((UUID) r[1]);
        }
        byPayer.forEach((acct, ids) -> star(out, ids, "SAME_PAYER_ACCOUNT", mask(acct)));
        return out;
    }

    private static void star(List<Edge> out, List<UUID> ids, String kind, String via) {
        for (int i = 1; i < ids.size(); i++) out.add(new Edge(ids.get(0), ids.get(i), kind, via));
    }

    /** Connected groups (union-find). */
    static List<Set<UUID>> components(List<Edge> edges) {
        Map<UUID, UUID> parent = new HashMap<>();
        for (Edge e : edges) union(parent, e.a(), e.b());
        Map<UUID, Set<UUID>> groups = new HashMap<>();
        for (UUID n : parent.keySet()) groups.computeIfAbsent(find(parent, n), k -> new LinkedHashSet<>()).add(n);
        return new ArrayList<>(groups.values());
    }

    private static UUID find(Map<UUID, UUID> parent, UUID x) {
        parent.putIfAbsent(x, x);
        UUID root = x;
        while (!parent.get(root).equals(root)) root = parent.get(root);
        while (!parent.get(x).equals(root)) {
            UUID next = parent.get(x);
            parent.put(x, root);
            x = next;
        }
        return root;
    }

    private static void union(Map<UUID, UUID> parent, UUID a, UUID b) {
        UUID ra = find(parent, a), rb = find(parent, b);
        if (!ra.equals(rb)) parent.put(ra, rb);
    }

    // ---------------------------------------------------------------- scoring

    private Component score(UUID tenantId, Set<UUID> group, List<Edge> all) {
        List<Edge> edges = all.stream().filter(e -> group.contains(e.a())).toList();
        Map<UUID, Object[]> people = new HashMap<>();
        for (tz.com.microfinace.customer.entities.Customer c : entityManager.createQuery("select c from Customer c where c.tenantId = :t and c.id in :ids",
                tz.com.microfinace.customer.entities.Customer.class).setParameter("t", tenantId).setParameter("ids", group).getResultList()) { // names are encrypted
            people.put(c.getId(), new Object[]{c.getId(), c.getCustomerNo(), c.getDisplayName(), c.getOfficerId(), c.getCreatedAt()});
        }
        Map<UUID, int[]> loans = new HashMap<>();
        for (Object[] r : entityManager.createQuery("select l.customerId, l.dpd from Loan l where l.tenantId = :t and l.customerId in :ids", Object[].class)
                .setParameter("t", tenantId).setParameter("ids", group).getResultList()) {
            int[] c = loans.computeIfAbsent((UUID) r[0], k -> new int[2]);
            c[0]++;
            if (Optional.ofNullable((Integer) r[1]).orElse(0) > 30) c[1]++;
        }
        Set<UUID> fpd = new HashSet<>(entityManager.createQuery("select l.customerId from Loan l, LoanInstalment i where i.loanId = l.id and l.tenantId = :t and l.customerId in :ids "
                        + "and i.number = 1 and i.dueDate < :cut and i.principalPaid = 0 and i.interestPaid = 0", UUID.class)
                .setParameter("t", tenantId).setParameter("ids", group).setParameter("cut", LocalDate.now().minusDays(30)).getResultList());
        boolean fieldApp = gate.usesFieldApp(tenantId);
        Set<UUID> visited = fieldApp ? new HashSet<>(entityManager.createQuery("select distinct v.customerId from FieldVisit v where v.tenantId = :t and v.customerId in :ids "
                + "and v.inLat is not null", UUID.class).setParameter("t", tenantId).setParameter("ids", group).getResultList()) : Set.copyOf(group);
        List<Node> nodes = new ArrayList<>();
        Map<UUID, Integer> byOfficer = new HashMap<>();
        int recent = 0;
        for (UUID id : group) {
            Object[] p = people.get(id);
            if (p == null) continue;
            int[] l = loans.getOrDefault(id, new int[2]);
            LocalDateTime created = (LocalDateTime) p[4];
            if (created != null && created.isAfter(LocalDateTime.now().minusDays(90))) recent++;
            if (p[3] != null) byOfficer.merge((UUID) p[3], 1, Integer::sum);
            nodes.add(new Node(id, p[1] + " " + p[2], (UUID) p[3], visited.contains(id), l[0], l[1], fpd.contains(id), created == null ? null : created.toLocalDate()));
        }
        int n = Math.max(1, nodes.size());
        long accountLinks = edges.stream().filter(e -> e.kind().startsWith("SAME_PAY")).count();
        double sameOfficer = byOfficer.values().stream().mapToInt(Integer::intValue).max().orElse(0) / (double) n;
        double fpdShare = nodes.stream().filter(Node::firstPaymentDefault).count() / (double) n;
        double arrearsShare = nodes.stream().filter(x -> x.inArrears() > 0).count() / (double) n;
        double unvisited = nodes.stream().filter(x -> !x.visited()).count() / (double) n;
        double recentShare = recent / (double) n;
        int score = (int) Math.round(Math.min(100, (accountLinks > 0 ? 35 : 0) + Math.min(15, accountLinks * 5) + 25 * fpdShare + 15 * arrearsShare
                + (sameOfficer >= 0.8 ? 15 : 0) + 15 * unvisited + 10 * recentShare + Math.min(10, n - 2)));
        String kind = accountLinks > 0 ? "MULE_RING" : sameOfficer >= 0.8 && (fpdShare >= 0.3 || unvisited >= 0.5) ? "GHOST_BORROWERS" : "LINKED_CUSTOMERS";
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("members", nodes.size());
        metrics.put("links", edges.size());
        metrics.put("linkKinds", edges.stream().collect(java.util.stream.Collectors.groupingBy(Edge::kind, TreeMap::new, java.util.stream.Collectors.counting())));
        metrics.put("sameOfficerShare", round(sameOfficer));
        metrics.put("firstPaymentDefaultShare", round(fpdShare));
        metrics.put("inArrearsShare", round(arrearsShare));
        metrics.put("withoutFieldVisitShare", fieldApp ? round(unvisited) : "field app not used");
        metrics.put("newCustomersShare", round(recentShare));
        nodes.sort(Comparator.comparing(Node::label));
        return new Component(kind, score, nodes, edges, metrics);
    }

    private static String describe(Component c) {
        Map<String, Object> m = c.metrics();
        return switch (c.kind()) {
            case "MULE_RING" -> c.nodes().size() + " customers moving money through shared accounts (" + m.get("linkKinds") + ")";
            case "GHOST_BORROWERS" -> c.nodes().size() + " linked customers of one officer: first-payment default " + m.get("firstPaymentDefaultShare")
                    + ", without a field visit " + m.get("withoutFieldVisitShare");
            default -> c.nodes().size() + " linked customers (" + m.get("linkKinds") + ")";
        };
    }

    private String country(UUID tenantId) {
        try {
            return tenantService.getTenant(tenantId).getCountryCode();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static BigDecimal round(double v) {
        return BigDecimal.valueOf(v).setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static String mask(String account) {
        return Blacklist.mask(account);
    }

    private static String hash(List<UUID> ids) {
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            ids.forEach(id -> d.update(id.toString().getBytes(StandardCharsets.UTF_8)));
            return HexFormat.of().formatHex(d.digest()).substring(0, 32);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
