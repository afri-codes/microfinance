package tz.com.microfinace.delinquency.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.delinquency.entities.*;
import tz.com.microfinace.delinquency.repositories.*;
import tz.com.microfinace.documentGeneration.services.OfferSms;
import tz.com.microfinace.eod.services.CollectionsRunner;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.notification.entities.NotificationEvent;
import tz.com.microfinace.notification.services.Notifier;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Delinquency and recovery (BP-27, BP-28, FR-COL-03 to 06). Every night each loan in arrears has a case in its DPD
 * bucket, owned by the bucket's collectors (or the loan officer) and ranked by priority; bucket moves send the
 * customer the bucket's notice; promises are checked and broken ones escalate; cleared arrears cure the case.
 * Collectors log calls and visits within contact hours and caps, send demand letters in order, notify guarantors and
 * offset savings with a second person's approval.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DelinquencyService implements CollectionsRunner {
    private static final Set<CollectionAction.Type> CONTACTS = EnumSet.of(CollectionAction.Type.CALL, CollectionAction.Type.VISIT, CollectionAction.Type.SMS);

    private final CollectionSettingsRepository settingsRepository;
    private final DelinquencyCaseRepository caseRepository;
    private final CollectionActionRepository actionRepository;
    private final PromiseToPayRepository promiseRepository;
    private final SavingsOffsetRepository offsetRepository;
    private final LoanPortfolio loanPortfolio;
    private final LoanService loanService;
    private final SavingsDirectory savingsDirectory;
    private final CustomerService customerService;
    private final TenantService tenantService;
    private final Notifier notifier;
    private final OfferSms sms;

    public record SettingsDto(int contactFromHour, int contactToHour, boolean contactOnSunday, int maxContactsPerDay, int maxContactsPerWeek,
                              int promiseGraceDays, int letterIntervalDays, Map<Bucket, List<UUID>> bucketOwners) {
    }

    public record ActionRequest(CollectionAction.Type type, CollectionAction.Outcome outcome, String notes, BigDecimal latitude, BigDecimal longitude) {
    }

    public record PromiseRequest(BigDecimal amount, LocalDate promiseDate) {
    }

    /** guarantorCustomerId: recover from that guarantor's savings instead of the borrower's (BP-28 step 5). */
    public record OffsetRequest(UUID savingsAccountId, BigDecimal amount, String reason, UUID guarantorCustomerId) {
    }

    public record AssignRequest(List<UUID> caseIds, UUID userId) {
    }

    public record BucketTile(Bucket bucket, int cases, BigDecimal amountOverdue) {
    }

    public record CaseView(DelinquencyCase delinquencyCase, String customerName, List<CollectionAction> actions, List<PromiseToPay> promises,
                           List<SavingsOffset> offsets, List<LoanPortfolio.GuarantorContact> guarantors, String contactWindow) {
    }

    public record BucketRates(Bucket firstBucket, int opened, int cured, BigDecimal cureRatePercent, int rolledWorse, BigDecimal rollRatePercent) {
    }

    public record Metrics(LocalDate from, LocalDate to, List<BucketRates> buckets, int promisesKept, int promisesBroken, BigDecimal promiseKeptPercent,
                          Map<UUID, BigDecimal> recoveredByCollector, int openCases) {
    }

    // ---------------------------------------------------------------- settings

    @Transactional(readOnly = true)
    public SettingsDto settings(AuthContext ctx) {
        return dto(settings(requireTenant(ctx)));
    }

    @Transactional
    public SettingsDto updateSettings(SettingsDto r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r.contactFromHour() < 0 || r.contactToHour() > 24 || r.contactFromHour() >= r.contactToHour()) {
            throw new AfriException("Contact hours must be a window within the day", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.maxContactsPerDay() < 1 || r.maxContactsPerWeek() < r.maxContactsPerDay()) {
            throw new AfriException("Allow at least one contact a day, and no fewer a week than a day", ResponseEnum.VALIDATION_ERROR);
        }
        CollectionSettings s = settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            CollectionSettings fresh = new CollectionSettings();
            fresh.setTenantId(tenantId);
            fresh.setCreatedBy(ctx.userId());
            return fresh;
        });
        s.setContactFromHour(r.contactFromHour());
        s.setContactToHour(r.contactToHour());
        s.setContactOnSunday(r.contactOnSunday());
        s.setMaxContactsPerDay(r.maxContactsPerDay());
        s.setMaxContactsPerWeek(r.maxContactsPerWeek());
        s.setPromiseGraceDays(Math.max(0, r.promiseGraceDays()));
        s.setLetterIntervalDays(Math.max(1, r.letterIntervalDays()));
        s.getBucketOwners().clear();
        if (r.bucketOwners() != null) r.bucketOwners().forEach((b, users) -> {
            if (users != null && !users.isEmpty()) s.getBucketOwners().put(b, users.stream().map(UUID::toString).collect(Collectors.joining(",")));
        });
        s.setUpdatedBy(ctx.userId());
        return dto(settingsRepository.save(s));
    }

    // ---------------------------------------------------------------- the nightly run (BP-27 steps 2-7)

    @Override
    @Transactional
    public String daily(UUID tenantId, LocalDate date, UUID actorId) {
        CollectionSettings s = settings(tenantId);
        Map<UUID, DelinquencyCase> open = caseRepository.findByTenantIdAndStatus(tenantId, CaseStatus.OPEN).stream()
                .collect(Collectors.toMap(DelinquencyCase::getLoanId, c -> c, (a, b) -> a));
        int opened = 0, moved = 0, cured = 0, closed = 0, kept = 0, broken = 0;
        Set<UUID> overdue = new HashSet<>();
        for (LoanPortfolio.Overdue o : loanPortfolio.overdueLoans(tenantId)) {
            overdue.add(o.loanId());
            DelinquencyCase c = open.get(o.loanId());
            Bucket bucket = Bucket.of(o.dpd());
            if (c == null) {
                c = new DelinquencyCase();
                c.setTenantId(tenantId);
                c.setLoanId(o.loanId());
                c.setLoanNo(o.loanNo());
                c.setCustomerId(o.customerId());
                c.setBranchId(o.branchId());
                c.setCurrency(o.currency());
                c.setBucket(bucket);
                c.setFirstBucket(bucket);
                c.setWorstBucket(bucket);
                c.setOpenedOn(date);
                c.setAssignedTo(owner(tenantId, s, bucket, o.officerId()));
                c.setCreatedBy(actorId);
                opened++;
                log.info("LOAN_DELINQUENT {} at {} days past due", o.loanNo(), o.dpd());
            } else if (c.getBucket() != bucket) {
                if (bucket.ordinal() > c.getWorstBucket().ordinal()) c.setWorstBucket(bucket);
                log.info("DELINQUENCY_BUCKET_CHANGED {} {} -> {}", o.loanNo(), c.getBucket(), bucket);
                Bucket was = c.getBucket();
                c.setBucket(bucket);
                // a new bucket has its own owners (the strategy changes with the bucket)
                c.setAssignedTo(owner(tenantId, s, bucket, o.officerId()));
                if (bucket.ordinal() > was.ordinal()) notice(c, o);
                moved++;
            }
            c.setDpd(o.dpd());
            c.setAmountOverdue(o.amountOverdue());
            c.setPrincipalOutstanding(o.principalOutstanding());
            c.setPriorityScore(priority(c));
            caseRepository.save(c);
        }
        for (DelinquencyCase c : open.values()) {
            if (overdue.contains(c.getLoanId())) continue;
            String status = loanPortfolio.status(tenantId, c.getLoanId()).orElse("CLOSED");
            c.setStatus("ACTIVE".equals(status) ? CaseStatus.CURED : CaseStatus.CLOSED);
            c.setClosedOn(date);
            c.setCloseReason("ACTIVE".equals(status) ? "arrears cleared" : "loan " + status.toLowerCase(Locale.ROOT).replace('_', ' '));
            caseRepository.save(c);
            if (c.getStatus() == CaseStatus.CURED) {
                cured++;
                log.info("DELINQUENCY_CURED {}", c.getLoanNo());
            } else closed++;
        }
        // promises (BP-28 step 3): kept when paid by the date plus grace, otherwise broken and escalated
        for (PromiseToPay p : promiseRepository.findByTenantIdAndStatus(tenantId, PromiseToPay.Status.OPEN)) {
            DelinquencyCase c = caseRepository.findById(p.getCaseId()).orElse(null);
            if (c == null) continue;
            BigDecimal paid = loanPortfolio.repaidSince(tenantId, c.getLoanId(), p.getMadeAt());
            if (paid.compareTo(p.getAmount()) >= 0) {
                p.setStatus(PromiseToPay.Status.KEPT);
                kept++;
            } else if (date.isAfter(p.getPromiseDate().plusDays(s.getPromiseGraceDays()))) {
                p.setStatus(PromiseToPay.Status.BROKEN);
                broken++;
                if (c.getStatus() == CaseStatus.OPEN) {
                    c.setBrokenPromises(c.getBrokenPromises() + 1);
                    c.setPriorityScore(priority(c));
                    caseRepository.save(c);
                    log.warn("PROMISE_TO_PAY_BROKEN {}: {} by {}, paid {}; case moves up for {}", c.getLoanNo(), p.getAmount(), p.getPromiseDate(), paid, c.getAssignedTo());
                }
            } else continue;
            p.setPaidAmount(paid);
            p.setSettledOn(date);
            promiseRepository.save(p);
        }
        return opened + " case(s) opened, " + moved + " moved bucket, " + cured + " cured, " + closed + " closed; promises " + kept + " kept, " + broken + " broken";
    }

    // ---------------------------------------------------------------- the queue and the case (W-40, W-41)

    /** A loan settled, refinanced or written off leaves the queue now, not at the next end of day. */
    @org.springframework.context.event.EventListener
    @Transactional
    public void on(tz.com.microfinace.loans.services.LoanEvent e) {
        if (e.type() != tz.com.microfinace.loans.services.LoanEvent.Type.LOAN_CLOSED && e.type() != tz.com.microfinace.loans.services.LoanEvent.Type.LOAN_WRITTEN_OFF) return;
        caseRepository.findFirstByTenantIdAndLoanIdAndStatus(e.tenantId(), e.id(), CaseStatus.OPEN).ifPresent(c -> {
            c.setStatus(CaseStatus.CLOSED);
            c.setClosedOn(LocalDate.now());
            c.setCloseReason(e.type() == tz.com.microfinace.loans.services.LoanEvent.Type.LOAN_WRITTEN_OFF ? "loan written off" : "loan closed");
            caseRepository.save(c);
        });
    }

    @Transactional(readOnly = true)
    public List<DelinquencyCase> queue(Bucket bucket, UUID assignee, UUID branch, AuthContext ctx) {
        return caseRepository.queue(requireTenant(ctx), bucket, assignee, branch);
    }

    @Transactional(readOnly = true)
    public List<BucketTile> tiles(AuthContext ctx) {
        Map<Bucket, List<DelinquencyCase>> by = caseRepository.findByTenantIdAndStatus(requireTenant(ctx), CaseStatus.OPEN).stream()
                .collect(Collectors.groupingBy(DelinquencyCase::getBucket, () -> new EnumMap<>(Bucket.class), Collectors.toList()));
        List<BucketTile> out = new ArrayList<>();
        for (Bucket b : Bucket.values()) {
            List<DelinquencyCase> in = by.getOrDefault(b, List.of());
            out.add(new BucketTile(b, in.size(), in.stream().map(DelinquencyCase::getAmountOverdue).reduce(BigDecimal.ZERO, BigDecimal::add)));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public CaseView get(UUID caseId, AuthContext ctx) {
        DelinquencyCase c = find(caseId, ctx);
        CollectionSettings s = settings(c.getTenantId());
        return new CaseView(c, customerService.getContact(c.getTenantId(), c.getCustomerId()).displayName(), actionRepository.findByCaseIdOrderByAt(c.getId()),
                promiseRepository.findByCaseIdOrderByMadeAt(c.getId()), offsetRepository.findByCaseIdOrderByCreatedAt(c.getId()),
                loanPortfolio.guarantors(c.getTenantId(), c.getLoanId()),
                String.format("%02d:00-%02d:00%s", s.getContactFromHour(), s.getContactToHour(), s.isContactOnSunday() ? "" : ", not on Sundays"));
    }

    @Transactional
    public List<DelinquencyCase> assign(AssignRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.userId() == null || r.caseIds() == null || r.caseIds().isEmpty()) throw new AfriException("Give the cases and the collector", ResponseEnum.VALIDATION_ERROR);
        List<DelinquencyCase> out = new ArrayList<>();
        for (UUID id : r.caseIds()) {
            DelinquencyCase c = caseRepository.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new AfriException("Case " + id + " not found", ResponseEnum.NOT_FOUND));
            c.setAssignedTo(r.userId());
            out.add(caseRepository.save(c));
        }
        return out;
    }

    /** A call, visit (with GPS), SMS or note; contacts only within contact hours and below the caps (FR-COL-04, W-40). */
    @Transactional
    public CollectionAction act(UUID caseId, ActionRequest r, AuthContext ctx) {
        DelinquencyCase c = openCase(caseId, ctx);
        if (r == null || r.type() == null || r.outcome() == null) throw new AfriException("Give the action type and outcome", ResponseEnum.VALIDATION_ERROR);
        if (EnumSet.of(CollectionAction.Type.LETTER, CollectionAction.Type.GUARANTOR_NOTICE, CollectionAction.Type.SAVINGS_OFFSET).contains(r.type())) {
            throw new AfriException("Letters, guarantor notices and offsets have their own actions", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.type() == CollectionAction.Type.VISIT && (r.latitude() == null || r.longitude() == null)) {
            throw new AfriException("A visit is recorded with its GPS location", ResponseEnum.VALIDATION_ERROR);
        }
        if (CONTACTS.contains(r.type())) requireContactAllowed(c, settings(c.getTenantId()));
        CollectionAction a = action(c, r.type(), r.outcome(), r.notes(), ctx.userId());
        a.setLatitude(r.latitude());
        a.setLongitude(r.longitude());
        return actionRepository.save(a);
    }

    /** Promise to pay (BP-28 step 3); a new one replaces the open one. */
    @Transactional
    public PromiseToPay promise(UUID caseId, PromiseRequest r, AuthContext ctx) {
        DelinquencyCase c = openCase(caseId, ctx);
        LocalDate today = LocalDate.now();
        if (r == null || r.amount() == null || r.amount().signum() <= 0 || r.promiseDate() == null) throw new AfriException("Give the amount and date", ResponseEnum.VALIDATION_ERROR);
        if (r.promiseDate().isBefore(today) || r.promiseDate().isAfter(today.plusDays(30))) {
            throw new AfriException("A promise is for a date within the next 30 days", ResponseEnum.VALIDATION_ERROR);
        }
        promiseRepository.findByCaseIdOrderByMadeAt(c.getId()).stream().filter(p -> p.getStatus() == PromiseToPay.Status.OPEN).forEach(p -> {
            p.setStatus(PromiseToPay.Status.REPLACED);
            promiseRepository.save(p);
        });
        PromiseToPay p = new PromiseToPay();
        p.setCaseId(c.getId());
        p.setTenantId(c.getTenantId());
        p.setAmount(r.amount());
        p.setPromiseDate(r.promiseDate());
        p.setMadeAt(LocalDateTime.now());
        p.setCreatedBy(ctx.userId());
        actionRepository.save(action(c, CollectionAction.Type.NOTE, CollectionAction.Outcome.PROMISE,
                "Promised " + c.getCurrency() + " " + r.amount().toPlainString() + " by " + r.promiseDate(), ctx.userId()));
        return promiseRepository.save(p);
    }

    /** Demand letters 1, 2 and final, in order and spaced (BP-28 step 8), in the customer's language; kept on the case. */
    @Transactional
    public CollectionAction letter(UUID caseId, AuthContext ctx) {
        DelinquencyCase c = openCase(caseId, ctx);
        CollectionSettings s = settings(c.getTenantId());
        if (c.getLettersSent() >= 3) throw new AfriException("The final demand letter was already sent", ResponseEnum.VALIDATION_ERROR);
        if (c.getLastLetterOn() != null && LocalDate.now().isBefore(c.getLastLetterOn().plusDays(s.getLetterIntervalDays()))) {
            throw new AfriException("The next letter can go from " + c.getLastLetterOn().plusDays(s.getLetterIntervalDays()), ResponseEnum.VALIDATION_ERROR);
        }
        CustomerContactView customer = customerService.getContact(c.getTenantId(), c.getCustomerId());
        String institution = tenantService.getTenant(c.getTenantId()).getLegalName();
        int n = c.getLettersSent() + 1;
        String text = DemandLetters.text(n, "sw".equals(customer.preferredLanguage()), customer.displayName(), c.getLoanNo(), c.getCurrency(), c.getAmountOverdue(),
                c.getDpd(), LocalDate.now(), institution);
        c.setLettersSent(n);
        c.setLastLetterOn(LocalDate.now());
        caseRepository.save(c);
        return actionRepository.save(action(c, CollectionAction.Type.LETTER, CollectionAction.Outcome.SENT, text, ctx.userId()));
    }

    /** Notice to the guarantors who accepted (BP-28 step 5), by SMS where possible; the notice is recorded either way. */
    @Transactional
    public CollectionAction notifyGuarantors(UUID caseId, AuthContext ctx) {
        DelinquencyCase c = openCase(caseId, ctx);
        List<LoanPortfolio.GuarantorContact> guarantors = loanPortfolio.guarantors(c.getTenantId(), c.getLoanId());
        if (guarantors.isEmpty()) throw new AfriException("The loan has no guarantors who accepted", ResponseEnum.VALIDATION_ERROR);
        CustomerContactView customer = customerService.getContact(c.getTenantId(), c.getCustomerId());
        String institution = tenantService.getTenant(c.getTenantId()).getLegalName();
        boolean sw = "sw".equals(customer.preferredLanguage());
        List<String> done = new ArrayList<>();
        for (LoanPortfolio.GuarantorContact g : guarantors) {
            String text = sw
                    ? institution + ": Ndugu " + g.name() + ", ulimdhamini " + customer.displayName() + " kwa mkopo " + c.getLoanNo() + ". Umechelewa siku " + c.getDpd()
                    + ", deni " + c.getCurrency() + " " + plain(c.getAmountOverdue()) + ". Tafadhali wasiliana nasi."
                    : institution + ": Dear " + g.name() + ", you guaranteed loan " + c.getLoanNo() + " of " + customer.displayName() + ". It is " + c.getDpd()
                    + " days overdue, " + c.getCurrency() + " " + plain(c.getAmountOverdue()) + ". Please contact us.";
            boolean sent = g.phone() != null && !g.phone().isBlank() && sms.configured();
            if (sent) sms.send(g.phone(), text);
            done.add(g.name() + (sent ? " (SMS)" : " (no SMS: phone or SMS not set up; deliver the notice by hand)"));
        }
        return actionRepository.save(action(c, CollectionAction.Type.GUARANTOR_NOTICE, CollectionAction.Outcome.SENT, "Guarantors notified: " + String.join("; ", done),
                ctx.userId()));
    }

    /** Offset of the borrower's savings against the arrears (BP-28 step 6): the maker's request. */
    @Transactional
    public SavingsOffset requestOffset(UUID caseId, OffsetRequest r, AuthContext ctx) {
        DelinquencyCase c = openCase(caseId, ctx);
        if (r == null || r.savingsAccountId() == null || r.amount() == null || r.amount().signum() <= 0 || r.reason() == null || r.reason().isBlank()) {
            throw new AfriException("Give the savings account, amount and reason", ResponseEnum.VALIDATION_ERROR);
        }
        UUID owner = savingsDirectory.customerOf(c.getTenantId(), r.savingsAccountId());
        if (r.guarantorCustomerId() == null) {
            if (!c.getCustomerId().equals(owner)) throw new AfriException("Only the borrower's own savings can be offset", ResponseEnum.VALIDATION_ERROR);
        } else {
            if (!r.guarantorCustomerId().equals(owner)) throw new AfriException("The savings account is not the guarantor's", ResponseEnum.VALIDATION_ERROR);
            BigDecimal guaranteed = loanPortfolio.guarantorLiabilities(c.getTenantId(), c.getLoanId()).get(r.guarantorCustomerId());
            if (guaranteed == null) throw new AfriException("This customer did not accept a guarantee of the loan", ResponseEnum.VALIDATION_ERROR);
            boolean noticed = actionRepository.findByCaseIdOrderByAt(c.getId()).stream().anyMatch(a -> a.getType() == CollectionAction.Type.GUARANTOR_NOTICE);
            if (!noticed) throw new AfriException("Notify the guarantors before recovering from them", ResponseEnum.VALIDATION_ERROR);
            BigDecimal taken = offsetRepository.findByCaseIdOrderByCreatedAt(c.getId()).stream()
                    .filter(x -> r.guarantorCustomerId().equals(x.getGuarantorCustomerId()) && x.getStatus() != SavingsOffset.Status.REJECTED)
                    .map(SavingsOffset::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (taken.add(r.amount()).compareTo(guaranteed) > 0) {
                throw new AfriException("The guarantor's liability is " + plain(guaranteed) + "; " + plain(taken) + " is already taken or waiting", ResponseEnum.VALIDATION_ERROR);
            }
        }
        if (r.amount().compareTo(c.getAmountOverdue()) > 0) {
            throw new AfriException("Offset at most the arrears of " + plain(c.getAmountOverdue()), ResponseEnum.VALIDATION_ERROR);
        }
        SavingsOffset o = new SavingsOffset();
        o.setCaseId(c.getId());
        o.setTenantId(c.getTenantId());
        o.setSavingsAccountId(r.savingsAccountId());
        o.setGuarantorCustomerId(r.guarantorCustomerId());
        o.setAmount(r.amount());
        o.setReason(r.reason().trim());
        o.setCreatedBy(ctx.userId());
        return offsetRepository.save(o);
    }

    @Transactional(readOnly = true)
    public List<SavingsOffset> pendingOffsets(AuthContext ctx) {
        return offsetRepository.findByTenantIdAndStatusOrderByCreatedAt(requireTenant(ctx), SavingsOffset.Status.PENDING);
    }

    /** The checker: approved, the savings are debited and the loan repaid in one go; the customer is told by the savings notice. */
    @Transactional
    public SavingsOffset decideOffset(UUID offsetId, boolean approve, String comment, AuthContext ctx) {
        SavingsOffset o = offsetRepository.findByIdAndTenantId(offsetId, requireTenant(ctx)).orElseThrow(() -> new AfriException("Offset not found", ResponseEnum.NOT_FOUND));
        if (o.getStatus() != SavingsOffset.Status.PENDING) throw new AfriException("The offset is " + o.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(o.getCreatedBy(), ctx.userId());
        DelinquencyCase c = caseRepository.findById(o.getCaseId()).orElseThrow();
        o.setDecidedBy(ctx.userId());
        o.setDecidedAt(LocalDateTime.now());
        o.setDecisionComment(comment == null || comment.isBlank() ? null : comment.trim());
        if (!approve) {
            if (o.getDecisionComment() == null) throw new AfriException("Say why the offset is refused", ResponseEnum.VALIDATION_ERROR);
            o.setStatus(SavingsOffset.Status.REJECTED);
            return offsetRepository.save(o);
        }
        String ref = "OFFSET-" + o.getId();
        o.setSavingsTransactionId(savingsDirectory.offsetForLoan(o.getTenantId(), o.getSavingsAccountId(), o.getAmount(), c.getLoanNo(), ref, ctx.userId()));
        o.setLoanTransactionId(loanService.repay(c.getLoanId(), new RepaymentRequest(o.getAmount(), Channel.SAVINGS_OFFSET, ref, "Offset from savings: " + o.getReason()),
                "OFFSET:" + o.getId(), ctx).getId());
        o.setStatus(SavingsOffset.Status.POSTED);
        actionRepository.save(action(c, CollectionAction.Type.SAVINGS_OFFSET, CollectionAction.Outcome.DONE,
                c.getCurrency() + " " + plain(o.getAmount()) + " offset from " + (o.getGuarantorCustomerId() == null ? "savings" : "the guarantor's savings") + ": "
                        + o.getReason(), ctx.userId()));
        return offsetRepository.save(o);
    }

    // ---------------------------------------------------------------- KPIs (BP-28)

    @Transactional(readOnly = true)
    public Metrics metrics(LocalDate from, LocalDate to, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate end = to == null ? LocalDate.now() : to, start = from == null ? end.minusMonths(3) : from;
        List<DelinquencyCase> cases = caseRepository.findByTenantIdAndOpenedOnBetween(tenantId, start, end);
        List<BucketRates> rates = new ArrayList<>();
        for (Bucket b : Bucket.values()) {
            List<DelinquencyCase> in = cases.stream().filter(c -> c.getFirstBucket() == b).toList();
            int cured = (int) in.stream().filter(c -> c.getStatus() == CaseStatus.CURED).count();
            int worse = (int) in.stream().filter(c -> c.getWorstBucket().ordinal() > b.ordinal()).count();
            rates.add(new BucketRates(b, in.size(), cured, pct(cured, in.size()), worse, pct(worse, in.size())));
        }
        List<PromiseToPay> promises = promiseRepository.findByTenantIdAndMadeAtBetween(tenantId, start.atStartOfDay(), end.plusDays(1).atStartOfDay());
        int kept = (int) promises.stream().filter(p -> p.getStatus() == PromiseToPay.Status.KEPT).count();
        int broken = (int) promises.stream().filter(p -> p.getStatus() == PromiseToPay.Status.BROKEN).count();
        Map<UUID, BigDecimal> recovered = new LinkedHashMap<>();
        for (DelinquencyCase c : cases) {
            if (c.getAssignedTo() == null) continue;
            recovered.merge(c.getAssignedTo(), loanPortfolio.repaidSince(tenantId, c.getLoanId(), c.getOpenedOn().atStartOfDay()), BigDecimal::add);
        }
        int open = caseRepository.findByTenantIdAndStatus(tenantId, CaseStatus.OPEN).size();
        return new Metrics(start, end, rates, kept, broken, pct(kept, kept + broken), recovered, open);
    }

    // ---------------------------------------------------------------- helpers

    /** Days past due, plus the share of the loan overdue (%), plus 25 a broken promise: the queue order (W-40). */
    static int priority(DelinquencyCase c) {
        BigDecimal base = c.getPrincipalOutstanding().max(BigDecimal.ONE);
        int share = c.getAmountOverdue().multiply(BigDecimal.valueOf(100)).divide(base, 0, RoundingMode.HALF_UP).min(BigDecimal.valueOf(100)).intValue();
        return c.getDpd() + share + 25 * c.getBrokenPromises();
    }

    /** The bucket's collector with the fewest open cases, or the loan officer when the bucket has none. */
    private UUID owner(UUID tenantId, CollectionSettings s, Bucket bucket, UUID officer) {
        String ids = s.getBucketOwners().get(bucket);
        if (ids == null || ids.isBlank()) return officer;
        return Arrays.stream(ids.split(",")).map(String::trim).filter(x -> !x.isEmpty()).map(UUID::fromString)
                .min(Comparator.comparingLong(u -> caseRepository.countByTenantIdAndStatusAndAssignedTo(tenantId, CaseStatus.OPEN, u))).orElse(officer);
    }

    private void notice(DelinquencyCase c, LoanPortfolio.Overdue o) {
        NotificationEvent event = switch (c.getBucket()) {
            case B31_60 -> NotificationEvent.COLLECTION_NOTICE_30;
            case B61_90 -> NotificationEvent.COLLECTION_NOTICE_60;
            case B91_180, B180_PLUS -> NotificationEvent.COLLECTION_NOTICE_90;
            case B1_30 -> null; // the 3-day overdue reminder covers it
        };
        if (event == null) return;
        notifier.notify(c.getTenantId(), c.getCustomerId(), event, event + ":" + c.getId(), Map.of("loanNo", c.getLoanNo(), "amountDue", plain(o.amountOverdue()),
                "currency", o.currency(), "daysOverdue", String.valueOf(o.dpd())));
    }

    private void requireContactAllowed(DelinquencyCase c, CollectionSettings s) {
        String zone = Optional.ofNullable(tenantService.getSettings(c.getTenantId()).getTimeZone()).orElse("Africa/Dar_es_Salaam");
        ZonedDateTime now = ZonedDateTime.now(ZoneId.of(zone));
        if (!s.isContactOnSunday() && now.getDayOfWeek() == DayOfWeek.SUNDAY) {
            throw new AfriException("Customers are not contacted on Sundays", ResponseEnum.VALIDATION_ERROR);
        }
        if (now.getHour() < s.getContactFromHour() || now.getHour() >= s.getContactToHour()) {
            throw new AfriException(String.format("Contact is allowed from %02d:00 to %02d:00", s.getContactFromHour(), s.getContactToHour()), ResponseEnum.VALIDATION_ERROR);
        }
        LocalDateTime today = now.toLocalDate().atStartOfDay();
        if (actionRepository.countByCaseIdAndTypeInAndAtAfter(c.getId(), CONTACTS, today) >= s.getMaxContactsPerDay()) {
            throw new AfriException("The customer was already contacted " + s.getMaxContactsPerDay() + " time(s) today", ResponseEnum.VALIDATION_ERROR);
        }
        if (actionRepository.countByCaseIdAndTypeInAndAtAfter(c.getId(), CONTACTS, today.minusDays(6)) >= s.getMaxContactsPerWeek()) {
            throw new AfriException("The customer was already contacted " + s.getMaxContactsPerWeek() + " times this week", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private CollectionAction action(DelinquencyCase c, CollectionAction.Type type, CollectionAction.Outcome outcome, String notes, UUID actorId) {
        CollectionAction a = new CollectionAction();
        a.setCaseId(c.getId());
        a.setTenantId(c.getTenantId());
        a.setType(type);
        a.setOutcome(outcome);
        a.setAt(LocalDateTime.now());
        a.setNotes(notes == null || notes.isBlank() ? null : notes.length() > 4000 ? notes.substring(0, 3997) + "..." : notes.trim());
        a.setActorId(actorId);
        a.setCreatedBy(actorId);
        c.setLastActionAt(a.getAt());
        caseRepository.save(c);
        return a;
    }

    CollectionSettings settings(UUID tenantId) {
        return settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            CollectionSettings d = new CollectionSettings();
            d.setTenantId(tenantId);
            return d;
        });
    }

    private static SettingsDto dto(CollectionSettings s) {
        Map<Bucket, List<UUID>> owners = new EnumMap<>(Bucket.class);
        s.getBucketOwners().forEach((b, ids) -> owners.put(b, Arrays.stream(ids.split(",")).filter(x -> !x.isBlank()).map(UUID::fromString).toList()));
        return new SettingsDto(s.getContactFromHour(), s.getContactToHour(), s.isContactOnSunday(), s.getMaxContactsPerDay(), s.getMaxContactsPerWeek(),
                s.getPromiseGraceDays(), s.getLetterIntervalDays(), owners);
    }

    private DelinquencyCase find(UUID id, AuthContext ctx) {
        return caseRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Case not found", ResponseEnum.NOT_FOUND));
    }

    private DelinquencyCase openCase(UUID id, AuthContext ctx) {
        DelinquencyCase c = find(id, ctx);
        if (c.getStatus() != CaseStatus.OPEN) throw new AfriException("The case is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
        return c;
    }

    private static String plain(BigDecimal v) {
        return String.format("%,.0f", v.setScale(0, RoundingMode.HALF_UP));
    }

    private static BigDecimal pct(int part, int whole) {
        return whole == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(part * 100.0 / whole).setScale(2, RoundingMode.HALF_UP);
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
