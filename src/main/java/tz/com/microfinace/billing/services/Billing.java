package tz.com.microfinace.billing.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.billing.entities.SubscriptionInvoice;
import tz.com.microfinace.billing.entities.TenantBilling;
import tz.com.microfinace.billing.entities.UsageRecord;
import tz.com.microfinace.billing.repositories.SubscriptionInvoiceRepository;
import tz.com.microfinace.billing.repositories.TenantBillingRepository;
import tz.com.microfinace.billing.repositories.UsageRecordRepository;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.common.PlanAllowance;
import tz.com.microfinace.common.SystemUserTypes;
import tz.com.microfinace.tenant.services.TenantLifecycleEvent;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Subscription billing (BP-02, FR-TEN-02). Plan limits are enforced where things are added (clients, active loans,
 * operating branches, staff users, SMS a month, file storage). A new institution gets a trial when it is activated;
 * platform staff convert it once it signs up. Each month's usage is metered and, for converted institutions, invoiced
 * at the plan's price, due in {@code billing.payment-days}. An institution whose trial ended unconverted, or with an
 * invoice unpaid past its grace days, becomes read-only: its staff can look but not change anything (customers keep
 * paying in) until it converts or pays.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class Billing implements PlanAllowance {
    static final Set<SubscriptionInvoice.Status> OPEN = EnumSet.of(SubscriptionInvoice.Status.ISSUED, SubscriptionInvoice.Status.VOID_REQUESTED);

    private final TenantBillingRepository billingRepository;
    private final UsageRecordRepository usageRepository;
    private final SubscriptionInvoiceRepository invoiceRepository;
    private final tz.com.microfinace.billing.repositories.ApiUsageDailyRepository apiUsageRepository;
    private final tz.com.microfinace.billing.repositories.UsageAlertRepository alertRepository;
    private final tz.com.microfinace.auth.services.AccountNotifier notices;
    @PersistenceContext
    private EntityManager entityManager;
    @Value("${billing.trial-days:30}")
    private int trialDays = 30;
    @Value("${billing.payment-days:14}")
    private int paymentDays = 14;
    /** Standing per tenant, cached briefly: every staff write asks. */
    private final Map<UUID, Cached> standingCache = new ConcurrentHashMap<>();

    public enum State { TRIAL, ACTIVE, GRACE, READ_ONLY }

    public record Standing(State state, String reason, LocalDate trialEndsOn, List<SubscriptionInvoice> overdue) {
        public boolean readOnly() {
            return state == State.READ_ONLY;
        }
    }

    record Cached(Standing standing, long at) {
    }

    public record Overage(BigDecimal perClient, BigDecimal perLoan, BigDecimal perSms, BigDecimal perMb, BigDecimal per1000ApiCalls) {
    }

    public record Plan(String code, String name, BigDecimal price, String currency, Map<Resource, Integer> limits, Integer apiCallsPerDay, Overage overage) {
    }

    public record Usage(Map<Resource, Long> used, Map<Resource, Integer> limits) {
    }

    public record Payment(LocalDate paidOn, String reference) {
    }

    // ---------------------------------------------------------------- limits

    @Override
    @Transactional(readOnly = true)
    public void requireRoom(UUID tenantId, Resource resource, long adding) {
        if (tenantId == null) return;
        Integer limit = plan(tenantId).limits().get(resource);
        if (limit == null) return;
        long used = count(tenantId, resource);
        if (used + adding > limit) {
            throw new AfriException("The subscription plan allows " + limit + " " + label(resource) + " and " + used + " are in use; ask the platform to move you to a larger plan",
                    ResponseEnum.VALIDATION_ERROR);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasRoom(UUID tenantId, Resource resource, long adding) {
        if (tenantId == null) return true;
        Integer limit = plan(tenantId).limits().get(resource);
        return limit == null || count(tenantId, resource) + adding <= limit;
    }

    @Transactional(readOnly = true)
    public Usage usage(UUID tenantId) {
        Map<Resource, Long> used = new EnumMap<>(Resource.class);
        for (Resource r : Resource.values()) used.put(r, count(tenantId, r));
        return new Usage(used, plan(tenantId).limits());
    }

    long count(UUID tenantId, Resource r) {
        LocalDateTime monthStart = YearMonth.now().atDay(1).atStartOfDay();
        Number n = switch (r) {
            case CLIENTS -> entityManager.createQuery("select count(c) from Customer c where c.tenantId = :t and c.status <> tz.com.microfinace.customer.entities.CustomerStatus.CLOSED", Long.class)
                    .setParameter("t", tenantId).getSingleResult();
            case ACTIVE_LOANS -> entityManager.createQuery("select count(l) from Loan l where l.tenantId = :t and l.status = tz.com.microfinace.loans.entities.LoanStatus.ACTIVE", Long.class)
                    .setParameter("t", tenantId).getSingleResult();
            case BRANCHES -> entityManager.createQuery("select count(o) from OrgUnit o where o.tenantId = :t and o.status = tz.com.microfinace.fieldOps.entities.OrgUnitStatus.ACTIVE"
                    + " and o.type in (tz.com.microfinace.fieldOps.entities.OrgUnitType.BRANCH, tz.com.microfinace.fieldOps.entities.OrgUnitType.SERVICE_CENTRE)", Long.class)
                    .setParameter("t", tenantId).getSingleResult();
            case USERS -> entityManager.createQuery("select count(u) from User u where u.tenantId = :t and u.deletedAt is null and u.type in :types", Long.class)
                    .setParameter("t", tenantId).setParameter("types", SystemUserTypes.STAFF).getSingleResult();
            case SMS_PER_MONTH -> entityManager.createQuery("select count(m) from NotificationMessage m where m.tenantId = :t and m.channel = 'SMS'"
                    + " and m.queuedAt is not null and m.createdAt >= :from", Long.class)
                    .setParameter("t", tenantId).setParameter("from", monthStart).getSingleResult();
            case STORAGE_MB -> {
                Number kb = entityManager.createQuery("select coalesce(sum(u.kbSize), 0) from Upload u where u.tenantId = :t", Number.class).setParameter("t", tenantId).getSingleResult();
                yield (kb == null ? 0 : kb.longValue() + 1023) / 1024;
            }
        };
        return n == null ? 0 : n.longValue();
    }

    Plan plan(UUID tenantId) {
        Object[] p = entityManager.createQuery("select p.code, p.name, p.price, p.currency, p.maxClients, p.maxLoans, p.maxBranches, p.maxUsers, p.maxSmsPerMonth, p.maxStorageMb,"
                        + " p.maxApiCallsPerDay, p.overagePerClient, p.overagePerLoan, p.overagePerSms, p.overagePerMb, p.overagePer1000ApiCalls"
                        + " from Tenant t join t.plan p where t.id = :t", Object[].class).setParameter("t", tenantId).getResultList().stream().findFirst()
                .orElseThrow(() -> new AfriException("Institution not found", ResponseEnum.NOT_FOUND));
        Map<Resource, Integer> limits = new EnumMap<>(Resource.class);
        Resource[] order = {Resource.CLIENTS, Resource.ACTIVE_LOANS, Resource.BRANCHES, Resource.USERS, Resource.SMS_PER_MONTH, Resource.STORAGE_MB};
        for (int i = 0; i < order.length; i++) if (p[4 + i] != null) limits.put(order[i], (Integer) p[4 + i]);
        return new Plan((String) p[0], (String) p[1], (BigDecimal) p[2], (String) p[3], limits, (Integer) p[10],
                new Overage((BigDecimal) p[11], (BigDecimal) p[12], (BigDecimal) p[13], (BigDecimal) p[14], (BigDecimal) p[15]));
    }

    private static String label(Resource r) {
        return switch (r) {
            case CLIENTS -> "clients";
            case ACTIVE_LOANS -> "active loans";
            case BRANCHES -> "branches";
            case USERS -> "staff users";
            case SMS_PER_MONTH -> "SMS this month";
            case STORAGE_MB -> "MB of files";
        };
    }

    // ---------------------------------------------------------------- trial and standing

    /** An activated institution starts its trial (one already on record keeps its standing, e.g. when reactivated). */
    @EventListener
    @Transactional
    public void on(TenantLifecycleEvent e) {
        if (e.type() != TenantLifecycleEvent.Type.ACTIVATED || billingRepository.findByTenantId(e.tenantId()).isPresent()) return;
        TenantBilling b = new TenantBilling();
        b.setTenantId(e.tenantId());
        b.setTrialEndsOn(LocalDate.now().plusDays(trialDays));
        b.setBillingEmail(e.contactEmail());
        b.setCreatedBy(e.actorId());
        billingRepository.save(b);
        standingCache.remove(e.tenantId());
        log.info("BILLING: {} on trial until {}", e.tenantCode(), b.getTrialEndsOn());
    }

    @Transactional(readOnly = true)
    public Standing standing(UUID tenantId) {
        Cached c = standingCache.get(tenantId);
        if (c != null && System.currentTimeMillis() - c.at() < 60_000) return c.standing();
        Standing s = computeStanding(tenantId, LocalDate.now());
        standingCache.put(tenantId, new Cached(s, System.currentTimeMillis()));
        return s;
    }

    Standing computeStanding(UUID tenantId, LocalDate today) {
        Optional<TenantBilling> billing = billingRepository.findByTenantId(tenantId);
        int grace = billing.map(TenantBilling::getGraceDays).orElse(14);
        if (billing.isPresent() && !Boolean.TRUE.equals(billing.get().getConverted())) {
            LocalDate end = billing.get().getTrialEndsOn();
            if (end != null && today.isAfter(end)) return new Standing(State.READ_ONLY, "The trial ended on " + end + "; sign up to continue", end, List.of());
            return new Standing(State.TRIAL, end == null ? "On trial" : "On trial until " + end, end, List.of());
        }
        List<SubscriptionInvoice> overdue = invoiceRepository.findByTenantIdAndStatusIn(tenantId, OPEN).stream()
                .filter(i -> today.isAfter(i.getDueOn())).sorted(Comparator.comparing(SubscriptionInvoice::getDueOn)).toList();
        if (overdue.isEmpty()) return new Standing(State.ACTIVE, null, null, List.of());
        SubscriptionInvoice oldest = overdue.get(0);
        if (today.isAfter(oldest.getDueOn().plusDays(grace))) {
            return new Standing(State.READ_ONLY, "Invoice " + oldest.getInvoiceNo() + " was due on " + oldest.getDueOn() + " and is unpaid", null, overdue);
        }
        return new Standing(State.GRACE, "Invoice " + oldest.getInvoiceNo() + " is overdue; the account becomes read-only after " + oldest.getDueOn().plusDays(grace), null, overdue);
    }

    @Transactional
    public TenantBilling convert(UUID tenantId, AuthContext ctx) {
        requirePlatform(ctx);
        TenantBilling b = billing(tenantId);
        if (Boolean.TRUE.equals(b.getConverted())) throw new AfriException("The institution is already subscribed", ResponseEnum.VALIDATION_ERROR);
        b.setConverted(true);
        b.setConvertedAt(LocalDateTime.now());
        b.setConvertedBy(ctx.userId());
        standingCache.remove(tenantId);
        return billingRepository.save(b);
    }

    @Transactional
    public TenantBilling terms(UUID tenantId, LocalDate trialEndsOn, Integer graceDays, String billingEmail, AuthContext ctx) {
        requirePlatform(ctx);
        TenantBilling b = billing(tenantId);
        if (trialEndsOn != null) {
            if (Boolean.TRUE.equals(b.getConverted())) throw new AfriException("The institution is subscribed; it has no trial", ResponseEnum.VALIDATION_ERROR);
            b.setTrialEndsOn(trialEndsOn);
        }
        if (graceDays != null) {
            if (graceDays < 0 || graceDays > 90) throw new AfriException("Grace is 0 to 90 days", ResponseEnum.VALIDATION_ERROR);
            b.setGraceDays(graceDays);
        }
        if (billingEmail != null) b.setBillingEmail(billingEmail.isBlank() ? null : billingEmail.trim());
        standingCache.remove(tenantId);
        return billingRepository.save(b);
    }

    // ---------------------------------------------------------------- metering and invoices

    /** On the 1st: last month's usage for every active institution, and its invoice when it is subscribed. */
    @Scheduled(cron = "${billing.invoice-cron:0 0 4 1 * *}")
    @SchedulerLock(name = "subscriptionInvoices", lockAtMostFor = "PT1H")
    public void monthly() {
        String period = YearMonth.now().minusMonths(1).toString();
        for (UUID tenantId : activeTenants()) {
            try {
                close(tenantId, period, null);
            } catch (Exception e) {
                log.error("BILLING: month {} of {} failed: {}", period, tenantId, e.getMessage());
            }
        }
    }

    /** Platform staff run a month by hand (a missed run, a new institution). Already-invoiced months are left alone. */
    @Transactional
    public List<SubscriptionInvoice> run(String period, AuthContext ctx) {
        requirePlatform(ctx);
        YearMonth m = parse(period);
        if (!m.isBefore(YearMonth.now())) throw new AfriException("A month is billed once it has ended", ResponseEnum.VALIDATION_ERROR);
        List<SubscriptionInvoice> out = new ArrayList<>();
        for (UUID tenantId : activeTenants()) close(tenantId, m.toString(), ctx.userId()).ifPresent(out::add);
        return out;
    }

    @Transactional
    public Optional<SubscriptionInvoice> close(UUID tenantId, String period, UUID actorId) {
        Plan plan = plan(tenantId);
        UsageRecord u = usageRepository.findByTenantIdAndPeriod(tenantId, period).orElseGet(() -> {
            Usage now = usage(tenantId);
            UsageRecord r = new UsageRecord();
            r.setTenantId(tenantId);
            r.setPeriod(period);
            r.setPlanCode(plan.code());
            r.setClients(now.used().get(Resource.CLIENTS));
            r.setActiveLoans(now.used().get(Resource.ACTIVE_LOANS));
            r.setBranches(now.used().get(Resource.BRANCHES));
            r.setUsers(now.used().get(Resource.USERS));
            YearMonth m = YearMonth.parse(period);
            r.setSmsSent(entityManager.createQuery("select count(m) from NotificationMessage m where m.tenantId = :t and m.channel = 'SMS'"
                            + " and m.queuedAt is not null and m.createdAt >= :from and m.createdAt < :to", Long.class)
                    .setParameter("t", tenantId).setParameter("from", m.atDay(1).atStartOfDay()).setParameter("to", m.plusMonths(1).atDay(1).atStartOfDay()).getSingleResult());
            r.setStorageMb(now.used().get(Resource.STORAGE_MB));
            r.setApiCalls(apiUsageRepository.total(tenantId, m.atDay(1), m.atEndOfMonth()));
            r.setCreatedBy(actorId);
            return usageRepository.save(r);
        });
        if (invoiceRepository.findByTenantIdAndPeriod(tenantId, period).isPresent()) return Optional.empty();
        Optional<TenantBilling> billing = billingRepository.findByTenantId(tenantId);
        if (billing.isPresent() && !Boolean.TRUE.equals(billing.get().getConverted())) return Optional.empty(); // trial months are free
        if (billing.isPresent() && billing.get().getConvertedAt() != null && YearMonth.from(billing.get().getConvertedAt()).isAfter(YearMonth.parse(period))) return Optional.empty();
        SubscriptionInvoice i = new SubscriptionInvoice();
        i.setInvoiceNo(DocumentNumbers.next("SUB", invoiceRepository::existsByInvoiceNo));
        i.setTenantId(tenantId);
        i.setPeriod(period);
        i.setPlanCode(plan.code());
        OverageCharge overage = overage(tenantId, plan, u, YearMonth.parse(period));
        i.setBaseAmount(plan.price());
        i.setOverageAmount(overage.amount());
        i.setOverageDetail(overage.detail().isEmpty() ? null : String.join("; ", overage.detail()));
        i.setAmount(plan.price().add(overage.amount()));
        i.setCurrency(plan.currency());
        i.setUsageId(u.getId());
        i.setIssuedOn(LocalDate.now());
        i.setDueOn(LocalDate.now().plusDays(paymentDays));
        i.setCreatedBy(actorId);
        log.info("BILLING: invoice for {} {} {} (overage {})", period, plan.code(), i.getAmount(), overage.amount());
        SubscriptionInvoice saved = invoiceRepository.save(i);
        billing.map(TenantBilling::getBillingEmail).ifPresent(to -> notices.sendNotice(to, tenantId, "Invoice " + saved.getInvoiceNo(),
                "Your invoice " + saved.getInvoiceNo() + " for " + period + " is " + saved.getAmount().toPlainString() + " " + saved.getCurrency()
                        + ", due on " + saved.getDueOn() + ". The PDF is in your subscription page."));
        return Optional.of(saved);
    }

    @Transactional
    public SubscriptionInvoice recordPayment(UUID invoiceId, Payment p, AuthContext ctx) {
        requirePlatform(ctx);
        SubscriptionInvoice i = invoice(invoiceId);
        if (i.getStatus() != SubscriptionInvoice.Status.ISSUED) throw new AfriException("The invoice is " + i.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (p == null || p.paidOn() == null || p.reference() == null || p.reference().isBlank()) throw new AfriException("Give the payment date and bank reference", ResponseEnum.VALIDATION_ERROR);
        if (p.paidOn().isAfter(LocalDate.now())) throw new AfriException("A payment is recorded once received", ResponseEnum.VALIDATION_ERROR);
        i.setStatus(SubscriptionInvoice.Status.PAID);
        i.setPaidOn(p.paidOn());
        i.setPaymentReference(p.reference().trim());
        i.setPaidRecordedBy(ctx.userId());
        standingCache.remove(i.getTenantId());
        return invoiceRepository.save(i);
    }

    @Transactional
    public SubscriptionInvoice requestVoid(UUID invoiceId, String reason, AuthContext ctx) {
        requirePlatform(ctx);
        SubscriptionInvoice i = invoice(invoiceId);
        if (i.getStatus() != SubscriptionInvoice.Status.ISSUED) throw new AfriException("The invoice is " + i.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (reason == null || reason.isBlank()) throw new AfriException("Give the reason", ResponseEnum.VALIDATION_ERROR);
        i.setStatus(SubscriptionInvoice.Status.VOID_REQUESTED);
        i.setVoidReason(reason.trim());
        i.setVoidRequestedBy(ctx.userId());
        return invoiceRepository.save(i);
    }

    /** By someone other than who asked; refused puts the invoice back as issued. */
    @Transactional
    public SubscriptionInvoice decideVoid(UUID invoiceId, boolean approve, AuthContext ctx) {
        requirePlatform(ctx);
        SubscriptionInvoice i = invoice(invoiceId);
        if (i.getStatus() != SubscriptionInvoice.Status.VOID_REQUESTED) throw new AfriException("The invoice is " + i.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(i.getVoidRequestedBy(), ctx.userId());
        i.setStatus(approve ? SubscriptionInvoice.Status.VOID : SubscriptionInvoice.Status.ISSUED);
        i.setVoidedBy(approve ? ctx.userId() : null);
        if (!approve) i.setVoidRequestedBy(null);
        standingCache.remove(i.getTenantId());
        return invoiceRepository.save(i);
    }

    // ---------------------------------------------------------------- overage (BP-02 step 3)

    public record OverageCharge(BigDecimal amount, List<String> detail) {
    }

    /** Units used above each limit, at the plan's overage prices. Month-end counts; API calls above the daily allowance, day by day. */
    OverageCharge overage(UUID tenantId, Plan plan, UsageRecord u, YearMonth month) {
        BigDecimal total = BigDecimal.ZERO;
        List<String> detail = new ArrayList<>();
        Overage o = plan.overage() == null ? new Overage(null, null, null, null, null) : plan.overage();
        Object[][] lines = {
                {"clients", u.getClients(), plan.limits().get(Resource.CLIENTS), o.perClient()},
                {"active loans", u.getActiveLoans(), plan.limits().get(Resource.ACTIVE_LOANS), o.perLoan()},
                {"SMS", u.getSmsSent(), plan.limits().get(Resource.SMS_PER_MONTH), o.perSms()},
                {"MB of files", u.getStorageMb(), plan.limits().get(Resource.STORAGE_MB), o.perMb()}};
        for (Object[] l : lines) {
            Long used = (Long) l[1];
            Integer limit = (Integer) l[2];
            BigDecimal price = (BigDecimal) l[3];
            if (used == null || limit == null || price == null || used <= limit) continue;
            BigDecimal amount = price.multiply(BigDecimal.valueOf(used - limit)).setScale(2, java.math.RoundingMode.HALF_UP);
            total = total.add(amount);
            detail.add(l[0] + ": " + (used - limit) + " above " + limit + " at " + price.toPlainString() + " = " + amount.toPlainString());
        }
        if (plan.apiCallsPerDay() != null && o.per1000ApiCalls() != null) {
            long above = apiUsageRepository.findByTenantIdAndUsageDateBetween(tenantId, month.atDay(1), month.atEndOfMonth()).stream()
                    .mapToLong(d -> Math.max(0, d.getCalls() - plan.apiCallsPerDay())).sum();
            if (above > 0) {
                BigDecimal amount = o.per1000ApiCalls().multiply(BigDecimal.valueOf(above)).divide(BigDecimal.valueOf(1000), 2, java.math.RoundingMode.HALF_UP);
                total = total.add(amount);
                detail.add("API calls: " + above + " above " + plan.apiCallsPerDay() + " a day at " + o.per1000ApiCalls().toPlainString() + " per 1,000 = " + amount.toPlainString());
            }
        }
        return new OverageCharge(total, detail);
    }

    // ---------------------------------------------------------------- usage warnings (BP-02 step 2)

    /** Scheduled run of {@link #warnUsage()} on one pod at a time (ShedLock cannot lock a method that returns a value). */
    @Scheduled(cron = "${billing.usage-warning-cron:0 15 6 * * *}")
    @SchedulerLock(name = "usageWarnings", lockAtMostFor = "PT30M")
    @Transactional
    public void scheduledWarnUsage() {
        warnUsage();
    }

    /** Daily: each limit an institution has reached 80% or 100% of this month is told once to its billing contact. */
    @Transactional
    public int warnUsage() {
        int sent = 0;
        String period = YearMonth.now().toString();
        for (UUID tenantId : activeTenants()) {
            try {
                Usage usage = usage(tenantId);
                for (Map.Entry<Resource, Integer> l : usage.limits().entrySet()) {
                    long used = usage.used().getOrDefault(l.getKey(), 0L);
                    int limit = l.getValue();
                    if (limit <= 0) continue;
                    int level = used >= limit ? 100 : used * 5 >= limit * 4L ? 80 : 0;
                    if (level == 0 || alertRepository.existsByTenantIdAndPeriodAndResourceAndLevel(tenantId, period, l.getKey().name(), level)) continue;
                    tz.com.microfinace.billing.entities.UsageAlert a = new tz.com.microfinace.billing.entities.UsageAlert();
                    a.setTenantId(tenantId);
                    a.setPeriod(period);
                    a.setResource(l.getKey().name());
                    a.setLevel(level);
                    a.setUsed(used);
                    a.setLimitValue(limit);
                    alertRepository.save(a);
                    String text = level == 100
                            ? "You have reached your plan's limit of " + limit + " " + label(l.getKey()) + ". New ones are refused until you move to a larger plan."
                            : "You have used " + used + " of your plan's " + limit + " " + label(l.getKey()) + " (80%). Consider a larger plan before the limit is reached.";
                    billingRepository.findByTenantId(tenantId).map(TenantBilling::getBillingEmail)
                            .ifPresent(to -> notices.sendNotice(to, tenantId, "Plan usage: " + label(l.getKey()), text));
                    log.info("BILLING: usage {}% of {} for {}", level, l.getKey(), tenantId);
                    sent++;
                }
            } catch (Exception e) {
                log.warn("BILLING: usage check of {} failed: {}", tenantId, e.getMessage());
            }
        }
        return sent;
    }

    // ---------------------------------------------------------------- plan changes (BP-02 step 4)

    /**
     * An upgrade applies at once; a downgrade waits for the next billing month and only if the institution's usage fits
     * the smaller plan's limits (checked now and again when it applies).
     */
    @Transactional
    public TenantBilling changePlan(UUID tenantId, String planCode, AuthContext ctx) {
        if (!ctx.isPlatform() && !tenantId.equals(ctx.tenantId())) throw new AfriException("Only your own institution's plan", ResponseEnum.FORBIDDEN);
        tz.com.microfinace.tenant.entities.SubscriptionPlan target = entityManager.createQuery("select p from SubscriptionPlan p where p.code = :c",
                tz.com.microfinace.tenant.entities.SubscriptionPlan.class).setParameter("c", planCode).getResultList().stream().findFirst()
                .orElseThrow(() -> new AfriException("Unknown plan " + planCode, ResponseEnum.VALIDATION_ERROR));
        tz.com.microfinace.tenant.entities.Tenant tenant = entityManager.find(tz.com.microfinace.tenant.entities.Tenant.class, tenantId);
        if (tenant == null) throw new AfriException("Institution not found", ResponseEnum.NOT_FOUND);
        if (tenant.getPlan().getCode().equals(planCode)) throw new AfriException("The institution is already on " + planCode, ResponseEnum.VALIDATION_ERROR);
        TenantBilling b = billing(tenantId);
        if (target.getPrice().compareTo(tenant.getPlan().getPrice()) >= 0) {
            tenant.setPlan(target);
            b.setPendingPlanCode(null);
            b.setPendingPlanFrom(null);
            log.info("BILLING: {} upgraded to {} by {}", tenantId, planCode, ctx.userId());
        } else {
            List<String> misfit = misfit(tenantId, target);
            if (!misfit.isEmpty()) throw new AfriException("Usage does not fit " + planCode + ": " + String.join("; ", misfit), ResponseEnum.VALIDATION_ERROR);
            b.setPendingPlanCode(planCode);
            b.setPendingPlanFrom(YearMonth.now().plusMonths(1).atDay(1));
            log.info("BILLING: {} to move down to {} on {}", tenantId, planCode, b.getPendingPlanFrom());
        }
        standingCache.remove(tenantId);
        return billingRepository.save(b);
    }

    /** On the 1st, after invoicing: downgrades that are due, if usage still fits. */
    @Scheduled(cron = "${billing.plan-change-cron:0 30 4 1 * *}")
    @SchedulerLock(name = "planChanges", lockAtMostFor = "PT30M")
    @Transactional
    public void applyPendingPlans() {
        for (TenantBilling b : billingRepository.findAll()) {
            if (b.getPendingPlanCode() == null || b.getPendingPlanFrom() == null || b.getPendingPlanFrom().isAfter(LocalDate.now())) continue;
            var target = entityManager.createQuery("select p from SubscriptionPlan p where p.code = :c", tz.com.microfinace.tenant.entities.SubscriptionPlan.class)
                    .setParameter("c", b.getPendingPlanCode()).getResultList().stream().findFirst().orElse(null);
            tz.com.microfinace.tenant.entities.Tenant tenant = entityManager.find(tz.com.microfinace.tenant.entities.Tenant.class, b.getTenantId());
            if (target != null && tenant != null && misfit(b.getTenantId(), target).isEmpty()) {
                tenant.setPlan(target);
                log.info("BILLING: {} moved down to {}", b.getTenantId(), target.getCode());
            } else {
                log.warn("BILLING: downgrade of {} to {} dropped: usage no longer fits", b.getTenantId(), b.getPendingPlanCode());
            }
            b.setPendingPlanCode(null);
            b.setPendingPlanFrom(null);
            billingRepository.save(b);
            standingCache.remove(b.getTenantId());
        }
    }

    private List<String> misfit(UUID tenantId, tz.com.microfinace.tenant.entities.SubscriptionPlan p) {
        List<String> out = new ArrayList<>();
        Map<Resource, Integer> limits = new EnumMap<>(Resource.class);
        if (p.getMaxClients() != null) limits.put(Resource.CLIENTS, p.getMaxClients());
        if (p.getMaxLoans() != null) limits.put(Resource.ACTIVE_LOANS, p.getMaxLoans());
        if (p.getMaxBranches() != null) limits.put(Resource.BRANCHES, p.getMaxBranches());
        if (p.getMaxUsers() != null) limits.put(Resource.USERS, p.getMaxUsers());
        if (p.getMaxStorageMb() != null) limits.put(Resource.STORAGE_MB, p.getMaxStorageMb());
        for (Map.Entry<Resource, Integer> l : limits.entrySet()) {
            long used = count(tenantId, l.getKey());
            if (used > l.getValue()) out.add(used + " " + label(l.getKey()) + " in use, the plan allows " + l.getValue());
        }
        return out;
    }

    /** The invoice as a PDF (BP-02 step 3): the institution sees its own, platform staff any. */
    @Transactional(readOnly = true)
    public byte[] invoicePdf(UUID invoiceId, AuthContext ctx) {
        SubscriptionInvoice i = invoice(invoiceId);
        if (!ctx.isPlatform() && !i.getTenantId().equals(ctx.tenantId())) throw new AfriException("Invoice not found", ResponseEnum.NOT_FOUND);
        String institution = entityManager.createQuery("select t.legalName from Tenant t where t.id = :t", String.class)
                .setParameter("t", i.getTenantId()).getResultList().stream().findFirst().orElse("");
        List<List<String>> rows = new ArrayList<>();
        BigDecimal base = i.getBaseAmount() == null ? i.getAmount() : i.getBaseAmount();
        rows.add(List.of("Plan " + i.getPlanCode() + ", " + i.getPeriod(), base.toPlainString()));
        if (i.getOverageDetail() != null) for (String line : i.getOverageDetail().split("; ")) rows.add(List.of("Overage: " + line.substring(0, line.lastIndexOf(" = ")),
                line.substring(line.lastIndexOf(" = ") + 3)));
        rows.add(List.of("Total (" + i.getCurrency() + ")", i.getAmount().toPlainString()));
        return tz.com.microfinace.documentGeneration.services.OfferPdf.report("Microfinance platform", "Invoice " + i.getInvoiceNo(),
                List.of("Bill to: " + institution, "Issued: " + i.getIssuedOn() + "    Due: " + i.getDueOn(), "Status: " + i.getStatus()
                        + (i.getPaidOn() != null ? " on " + i.getPaidOn() + " (" + i.getPaymentReference() + ")" : "")),
                List.of(new tz.com.microfinace.documentGeneration.services.OfferPdf.ReportTable("Charges", List.of("Item", "Amount"), rows)));
    }

    // ---------------------------------------------------------------- views

    @Transactional(readOnly = true)
    public Map<String, Object> account(UUID tenantId) {
        Plan plan = plan(tenantId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("plan", plan);
        out.put("standing", computeStanding(tenantId, LocalDate.now()));
        out.put("billing", billingRepository.findByTenantId(tenantId).orElse(null));
        out.put("usage", usage(tenantId));
        out.put("history", usageRepository.findTop24ByTenantIdOrderByPeriodDesc(tenantId));
        out.put("invoices", invoiceRepository.findByTenantIdOrderByPeriodDesc(tenantId));
        out.put("usageAlerts", alertRepository.findByTenantIdAndPeriodOrderByCreatedAt(tenantId, YearMonth.now().toString()));
        out.put("apiCallsThisMonth", apiUsageRepository.total(tenantId, YearMonth.now().atDay(1), LocalDate.now()));
        return out;
    }

    @Transactional(readOnly = true)
    public List<SubscriptionInvoice> openInvoices(AuthContext ctx) {
        requirePlatform(ctx);
        return invoiceRepository.findTop500ByStatusInOrderByDueOn(OPEN);
    }

    // ---------------------------------------------------------------- helpers

    private List<UUID> activeTenants() {
        return entityManager.createQuery("select t.id from Tenant t where t.status = tz.com.microfinace.tenant.entities.TenantStatus.ACTIVE", UUID.class).getResultList();
    }

    private TenantBilling billing(UUID tenantId) {
        plan(tenantId); // the institution exists
        return billingRepository.findByTenantId(tenantId).orElseGet(() -> {
            TenantBilling b = new TenantBilling();
            b.setTenantId(tenantId);
            b.setConverted(true); // onboarded before billing: already a customer
            return b;
        });
    }

    private SubscriptionInvoice invoice(UUID id) {
        return invoiceRepository.findById(id).orElseThrow(() -> new AfriException("Invoice not found", ResponseEnum.NOT_FOUND));
    }

    private static YearMonth parse(String period) {
        try {
            return YearMonth.parse(period);
        } catch (Exception e) {
            throw new AfriException("Give the month as yyyy-MM", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private static void requirePlatform(AuthContext ctx) {
        if (!ctx.isPlatform()) throw new AfriException("Only platform staff manage billing", ResponseEnum.FORBIDDEN);
    }
}
