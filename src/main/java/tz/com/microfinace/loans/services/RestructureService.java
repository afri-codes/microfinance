package tz.com.microfinace.loans.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.SecureTokens;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.documentGeneration.services.OfferSms;
import tz.com.microfinace.loans.entities.*;
import tz.com.microfinace.loans.repositories.*;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.GlRole;
import tz.com.microfinace.product.services.ProductCatalog;
import tz.com.microfinace.product.services.ScheduleCalculator;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Restructure, reschedule and moratorium (BP-24, FR-LON-17). The officer records the reason and the change; the
 * simulation shows the new schedule against the old; the customer agrees (one-time code or signed paper); someone
 * other than the requester and the original approver approves, within the limit on restructures. Applying it keeps the
 * old schedule as a version, carries (or capitalises) the overdue interest, re-spreads the deferred fees at the new
 * effective rate, flags the loan RESTRUCTURED and keeps its risk class until it is cured by on-time payments.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RestructureService {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int OTP_MINUTES = 10, MAX_ATTEMPTS = 5;

    private final LoanRepository loanRepository;
    private final LoanInstalmentRepository instalmentRepository;
    private final LoanApplicationRepository applicationRepository;
    private final LoanRestructureRepository restructureRepository;
    private final LoanScheduleVersionRepository versionRepository;
    private final LendingRulesRepository rulesRepository;
    private final LoanBook book;
    private final ProductCatalog productCatalog;
    private final CustomerService customerService;
    private final OfferSms sms;
    private final ApplicationEventPublisher eventPublisher;
    private final tz.com.microfinace.tenant.services.TenantService tenantService;
    private final tz.com.microfinace.DocumentManagement.services.FileService fileService;

    public record Request(RestructureType type, String reason, UUID evidenceFileId, Integer newTenure, BigDecimal newRate, Integer moratoriumPeriods,
                         Boolean capitaliseArrears, Boolean waivePenalties) {
        public Request { // left out means no
            capitaliseArrears = Boolean.TRUE.equals(capitaliseArrears);
            waivePenalties = Boolean.TRUE.equals(waivePenalties);
        }
    }

    public record Row(int number, LocalDate dueDate, BigDecimal principal, BigDecimal interest, BigDecimal fees, BigDecimal penalties, BigDecimal total) {
    }

    /** What the customer agrees to (W-38): the remaining old schedule against the new one. */
    public record Simulation(BigDecimal principalOutstanding, BigDecimal overdueInterest, BigDecimal feesDue, BigDecimal penalties, BigDecimal newPrincipal,
                             BigDecimal rate, int tenure, List<Row> oldRemaining, List<Row> newSchedule, BigDecimal oldTotal, BigDecimal newTotal,
                             BigDecimal oldInstalment, BigDecimal newInstalment) {
    }

    public record RulesDto(int maxRestructures, int cureOnTimePayments, BigDecimal topUpMinRepaidPercent, int topUpMaxLateDays, int coolingOffDays) {
    }

    // ---------------------------------------------------------------- rules

    public LendingRules rules(UUID tenantId) {
        return rulesRepository.findByTenantId(tenantId).orElseGet(LendingRules::new);
    }

    @Transactional(readOnly = true)
    public RulesDto rules(AuthContext ctx) {
        LendingRules r = rules(requireTenant(ctx));
        return new RulesDto(r.getMaxRestructures(), r.getCureOnTimePayments(), r.getTopUpMinRepaidPercent(), r.getTopUpMaxLateDays(), r.getCoolingOffDays());
    }

    @Transactional
    public RulesDto updateRules(RulesDto r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r.maxRestructures() < 0 || r.cureOnTimePayments() < 1 || r.topUpMaxLateDays() < 0 || r.coolingOffDays() < 0 || r.coolingOffDays() > 30
                || r.topUpMinRepaidPercent() == null || r.topUpMinRepaidPercent().signum() < 0 || r.topUpMinRepaidPercent().compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new AfriException("Restructures from 0, cure from 1 payment, top-up repaid 0-100%, cooling-off 0-30 days", ResponseEnum.VALIDATION_ERROR);
        }
        LendingRules s = rulesRepository.findByTenantId(tenantId).orElseGet(() -> {
            LendingRules fresh = new LendingRules();
            fresh.setTenantId(tenantId);
            fresh.setCreatedBy(ctx.userId());
            return fresh;
        });
        s.setMaxRestructures(r.maxRestructures());
        s.setCureOnTimePayments(r.cureOnTimePayments());
        s.setTopUpMinRepaidPercent(r.topUpMinRepaidPercent());
        s.setTopUpMaxLateDays(r.topUpMaxLateDays());
        s.setCoolingOffDays(r.coolingOffDays());
        s.setUpdatedBy(ctx.userId());
        rulesRepository.save(s);
        return rules(ctx);
    }

    // ---------------------------------------------------------------- request, agreement, approval

    @Transactional(readOnly = true)
    public Simulation simulate(UUID loanId, Request r, AuthContext ctx) {
        Loan loan = active(loanId, ctx);
        return plan(loan, r, LocalDate.now()).simulation();
    }

    @Transactional
    public LoanRestructure request(UUID loanId, Request r, AuthContext ctx) {
        Loan loan = active(loanId, ctx);
        if (r.reason() == null || r.reason().isBlank()) throw new AfriException("Record the reason (e.g. illness, business loss, drought)", ResponseEnum.VALIDATION_ERROR);
        if (restructureRepository.existsByTenantIdAndLoanIdAndStatusIn(loan.getTenantId(), loanId,
                EnumSet.of(LoanRestructure.Status.PENDING_ACCEPTANCE, LoanRestructure.Status.PENDING_APPROVAL))) {
            throw new AfriException("A restructure of " + loan.getLoanNo() + " is already in progress", ResponseEnum.VALIDATION_ERROR);
        }
        Plan p = plan(loan, r, LocalDate.now());
        LoanRestructure x = new LoanRestructure();
        x.setTenantId(loan.getTenantId());
        x.setLoanId(loanId);
        x.setLoanNo(loan.getLoanNo());
        x.setType(r.type());
        x.setReason(r.reason().trim());
        x.setEvidenceFileId(r.evidenceFileId());
        x.setNewTenure(p.simulation().tenure());
        x.setNewRate(p.simulation().rate());
        x.setMoratoriumPeriods(Optional.ofNullable(r.moratoriumPeriods()).orElse(0));
        x.setCapitaliseArrears(r.capitaliseArrears());
        x.setWaivePenalties(r.waivePenalties());
        x.setSimulation(JSON.writeValueAsString(p.simulation()));
        x.setOldTotalPayable(p.simulation().oldTotal());
        x.setNewTotalPayable(p.simulation().newTotal());
        x.setCreatedBy(ctx.userId());
        x = restructureRepository.save(x);
        x.setAddendumSha256(tz.com.microfinace.documentGeneration.services.LoanOfferService.sha256(render(loan, x)));
        return restructureRepository.save(x);
    }

    /** The addendum PDF (the same bytes every time for the same restructure, so its hash identifies what was agreed). */
    @Transactional(readOnly = true)
    public byte[] addendum(UUID id, AuthContext ctx) {
        LoanRestructure x = restructureRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Restructure not found", ResponseEnum.NOT_FOUND));
        return render(loanRepository.findById(x.getLoanId()).orElseThrow(), x);
    }

    private byte[] render(Loan loan, LoanRestructure x) {
        Simulation s = JSON.readValue(x.getSimulation(), Simulation.class);
        CustomerContactView c = customerService.getContact(loan.getTenantId(), loan.getCustomerId());
        var tenant = tenantService.getTenant(loan.getTenantId());
        java.util.function.Function<Row, tz.com.microfinace.documentGeneration.dto.Addendum.Row> row = r -> new tz.com.microfinace.documentGeneration.dto.Addendum.Row(
                r.number(), r.dueDate(), r.principal(), r.interest(), r.fees(), r.penalties(), r.total());
        return tz.com.microfinace.documentGeneration.services.OfferPdf.addendum(new tz.com.microfinace.documentGeneration.dto.Addendum(
                "sw".equals(c.preferredLanguage()) ? "sw" : "en", tenant.getLegalName(), tenant.getContactPhone(), tenant.getContactEmail(), c.displayName(),
                c.customerNo(), loan.getLoanNo(), x.getCreatedAt() == null ? LocalDate.now() : x.getCreatedAt().toLocalDate(), x.getType().name(), x.getReason(),
                loan.getCurrency(), s.principalOutstanding(), s.overdueInterest(), s.penalties(), x.isWaivePenalties(), x.isCapitaliseArrears(), s.newPrincipal(),
                s.rate(), s.tenure(), s.oldRemaining().stream().map(row).toList(), s.newSchedule().stream().map(row).toList(), s.oldTotal(), s.newTotal(),
                s.oldInstalment(), s.newInstalment(), reference(x)));
    }

    static String reference(LoanRestructure x) {
        return "RS-" + x.getId().toString().substring(0, 8).toUpperCase(java.util.Locale.ROOT);
    }

    /** The addendum's key figures and a one-time code to the customer's phone (as for an offer, BP-21). */
    @Transactional
    public LoanRestructure sendCode(UUID id, AuthContext ctx) {
        LoanRestructure x = inStatus(id, LoanRestructure.Status.PENDING_ACCEPTANCE, ctx);
        Loan loan = loanRepository.findById(x.getLoanId()).orElseThrow();
        CustomerContactView c = customerService.getContact(loan.getTenantId(), loan.getCustomerId());
        if (c.phone() == null || c.phone().isBlank() || !sms.configured()) {
            throw new AfriException("No phone or SMS: have the customer sign the addendum on paper and upload it", ResponseEnum.VALIDATION_ERROR);
        }
        Simulation s = JSON.readValue(x.getSimulation(), Simulation.class);
        String code = SecureTokens.newCode();
        boolean sw = "sw".equals(c.preferredLanguage());
        sms.send(c.phone(), sw
                ? "Namba " + code + " ni kukubali mabadiliko ya mkopo " + loan.getLoanNo() + ": marejesho " + s.newSchedule().size() + " ya " + loan.getCurrency() + " "
                + money(s.newInstalment()) + " (zamani " + money(s.oldInstalment()) + "), jumla " + loan.getCurrency() + " " + money(s.newTotal()) + ". Nyongeza " + reference(x)
                + ". Dakika " + OTP_MINUTES + "."
                : "Code " + code + " accepts the change to loan " + loan.getLoanNo() + ": " + s.newSchedule().size() + " instalments of " + loan.getCurrency() + " "
                + money(s.newInstalment()) + " (was " + money(s.oldInstalment()) + "), total " + loan.getCurrency() + " " + money(s.newTotal()) + ". Addendum " + reference(x)
                + ". Valid " + OTP_MINUTES + " minutes.");
        x.setOtpHash(SecureTokens.hash(code));
        x.setOtpSentAt(LocalDateTime.now());
        x.setOtpAttempts(0);
        return restructureRepository.save(x);
    }

    @Transactional(noRollbackFor = AfriException.class)
    public LoanRestructure accept(UUID id, String code, AuthContext ctx) {
        LoanRestructure x = inStatus(id, LoanRestructure.Status.PENDING_ACCEPTANCE, ctx);
        if (x.getOtpHash() == null) throw new AfriException("Send the customer the code first", ResponseEnum.VALIDATION_ERROR);
        if (x.getOtpSentAt().plusMinutes(OTP_MINUTES).isBefore(LocalDateTime.now()) || x.getOtpAttempts() >= MAX_ATTEMPTS) {
            throw new AfriException("The code has expired; send a new one", ResponseEnum.VALIDATION_ERROR);
        }
        if (!x.getOtpHash().equals(SecureTokens.hash(code == null ? "" : code.trim()))) {
            x.setOtpAttempts(x.getOtpAttempts() + 1);
            restructureRepository.save(x);
            throw new AfriException("The code is not right", ResponseEnum.VALIDATION_ERROR);
        }
        x.setOtpHash(null);
        return accepted(x, "OTP", null);
    }

    @Transactional
    public LoanRestructure acceptOnPaper(UUID id, UUID signedFileId, AuthContext ctx) {
        LoanRestructure x = inStatus(id, LoanRestructure.Status.PENDING_ACCEPTANCE, ctx);
        if (signedFileId == null) throw new AfriException("Upload the signed addendum and give its file id", ResponseEnum.VALIDATION_ERROR);
        Object file;
        try {
            file = fileService.getFileById(signedFileId.toString(), ctx);
        } catch (RuntimeException e) {
            file = null;
        }
        if (file == null) throw new AfriException("The signed addendum " + signedFileId + " is not among the uploaded files", ResponseEnum.VALIDATION_ERROR);
        return accepted(x, "WET_SIGNATURE", signedFileId);
    }

    /** Approval by someone other than the requester and the loan's original approver (a higher authority, BP-24 step 3). */
    @Transactional
    public LoanRestructure approve(UUID id, String comment, AuthContext ctx) {
        LoanRestructure x = inStatus(id, LoanRestructure.Status.PENDING_APPROVAL, ctx);
        AccessChangeRequest.requireDifferent(x.getCreatedBy(), ctx.userId());
        Loan loan = loanRepository.findById(x.getLoanId()).orElseThrow();
        UUID originalApprover = applicationRepository.findById(loan.getApplicationId()).map(LoanApplication::getDecidedBy).orElse(null);
        if (Objects.equals(originalApprover, ctx.userId())) {
            throw new AfriException("A restructure is approved above the original approver; ask a higher authority", ResponseEnum.FORBIDDEN);
        }
        if (loan.getStatus() != LoanStatus.ACTIVE) throw new AfriException("Loan " + loan.getLoanNo() + " is " + loan.getStatus(), ResponseEnum.VALIDATION_ERROR);
        apply(loan, x, ctx.userId());
        x.setStatus(LoanRestructure.Status.APPLIED);
        x.setApprovedBy(ctx.userId());
        x.setApprovedAt(LocalDateTime.now());
        x.setDecisionComment(comment == null || comment.isBlank() ? null : comment.trim());
        return restructureRepository.save(x);
    }

    @Transactional
    public LoanRestructure reject(UUID id, String reason, AuthContext ctx) {
        LoanRestructure x = restructureRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Restructure not found", ResponseEnum.NOT_FOUND));
        if (x.getStatus() != LoanRestructure.Status.PENDING_ACCEPTANCE && x.getStatus() != LoanRestructure.Status.PENDING_APPROVAL) {
            throw new AfriException("The restructure is " + x.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        if (reason == null || reason.isBlank()) throw new AfriException("Say why", ResponseEnum.VALIDATION_ERROR);
        x.setStatus(LoanRestructure.Status.REJECTED);
        x.setDecisionComment(reason.trim());
        return restructureRepository.save(x);
    }

    @Transactional(readOnly = true)
    public List<LoanRestructure> ofLoan(UUID loanId, AuthContext ctx) {
        return restructureRepository.findByTenantIdAndLoanIdOrderByCreatedAt(requireTenant(ctx), loanId);
    }

    @Transactional(readOnly = true)
    public List<LoanRestructure> pending(AuthContext ctx) {
        return restructureRepository.findByTenantIdAndStatusOrderByCreatedAt(requireTenant(ctx), LoanRestructure.Status.PENDING_APPROVAL);
    }

    /** Earlier schedule versions (W-38: original and restructure versions, side by side). */
    @Transactional(readOnly = true)
    public List<LoanScheduleVersion> versions(UUID loanId, AuthContext ctx) {
        loanRepository.findByIdAndTenantId(loanId, requireTenant(ctx)).orElseThrow(() -> new AfriException("Loan not found", ResponseEnum.NOT_FOUND));
        return versionRepository.findByLoanIdOrderByVersionNo(loanId);
    }

    // ---------------------------------------------------------------- the plan and applying it

    private record Plan(Simulation simulation, LoanBook.Settlement quote, ScheduleCalculator.Schedule schedule, BigDecimal carriedInterest, BigDecimal carriedFees,
                        BigDecimal carriedPenalties, BigDecimal recognised, BigDecimal suspended) {
    }

    private Plan plan(Loan loan, Request r, LocalDate today) {
        return plan(loan, r, today, false);
    }

    private Plan plan(Loan loan, Request r, LocalDate today, boolean relief) {
        if (r == null || r.type() == null) throw new AfriException("Give the type of restructure", ResponseEnum.VALIDATION_ERROR);
        if (LoanBook.islamic(productCatalog.getVersion(loan.getTenantId(), loan.getProductVersionId())) != null) {
            // BP-67: the sale price is fixed; a restructure here re-prices or capitalises, which would add profit for time
            throw new AfriException(loan.getLoanNo() + " is an Islamic financing: its profit is fixed and cannot be re-priced or capitalised; "
                    + "agree any relief with the Sharia compliance officer", ResponseEnum.VALIDATION_ERROR);
        }
        LendingRules rules = rules(loan.getTenantId());
        int done = Optional.ofNullable(loan.getRestructureCount()).orElse(0);
        if (!relief && done >= rules.getMaxRestructures()) {
            throw new AfriException(loan.getLoanNo() + " was restructured " + done + " time(s); the limit is " + rules.getMaxRestructures(), ResponseEnum.VALIDATION_ERROR);
        }
        VersionResponse v = productCatalog.getVersion(loan.getTenantId(), loan.getProductVersionId());
        List<LoanInstalment> schedule = instalmentRepository.findByLoanIdOrderByNumber(loan.getId());
        List<LoanInstalment> open = schedule.stream().filter(i -> i.totalOutstanding().signum() > 0).toList();
        if (open.isEmpty()) throw new AfriException("Nothing is left to reschedule", ResponseEnum.VALIDATION_ERROR);
        LoanBook.Settlement quote = book.payoff(loan, schedule, v, today);
        BigDecimal recognised = sum(schedule, LoanInstalment::getInterestRecognised), suspended = sum(schedule, LoanInstalment::getInterestSuspended);
        if (r.capitaliseArrears() && suspended.signum() > 0) {
            throw new AfriException("Interest held in suspense (non-performing loan) is not capitalised; keep it due on the first new instalment", ResponseEnum.VALIDATION_ERROR);
        }
        int remaining = (int) schedule.stream().filter(i -> i.getDueDate().isAfter(today) && i.totalOutstanding().signum() > 0).count();
        int tenure = r.newTenure() != null ? r.newTenure() : Math.max(1, remaining);
        BigDecimal rate = r.newRate() != null ? r.newRate() : loan.getRate();
        int moratorium = Optional.ofNullable(r.moratoriumPeriods()).orElse(0);
        switch (r.type()) {
            case TENURE_EXTENSION -> {
                if (tenure <= remaining) throw new AfriException("An extension needs more than the " + remaining + " instalment(s) left", ResponseEnum.VALIDATION_ERROR);
            }
            case RATE_CHANGE -> {
                if (rate.compareTo(loan.getRate()) == 0) throw new AfriException("Give the new rate", ResponseEnum.VALIDATION_ERROR);
            }
            case MORATORIUM_PRINCIPAL, MORATORIUM_FULL -> {
                if (moratorium < 1 || moratorium > 6) throw new AfriException("A moratorium is for 1 to 6 instalment periods", ResponseEnum.VALIDATION_ERROR);
            }
            case INSTALMENT_REDUCTION -> { }
        }
        if (tenure < 1 || tenure > 120) throw new AfriException("The new tenure is 1 to 120 instalments", ResponseEnum.VALIDATION_ERROR);
        if (rate.signum() < 0) throw new AfriException("The rate cannot be negative", ResponseEnum.VALIDATION_ERROR);
        BigDecimal interest = quote.quote().getInterest(), fees = quote.quote().getFees(), penalties = quote.quote().getPenalties();
        BigDecimal principal = quote.quote().getPrincipal();
        BigDecimal newPrincipal = r.capitaliseArrears() ? principal.add(interest) : principal;
        int periodDays = 365 / loan.getFrequency().periodsPerYear();
        int scale = LoanBook.round(BigDecimal.ONE, loan.getCurrency()).scale();
        ScheduleCalculator.Schedule s = ScheduleCalculator.calculate(new ScheduleCalculator.Input(newPrincipal, tenure, loan.getFrequency(), loan.getInterestMethod(), rate,
                v.getLoanTerms() == null || v.getLoanTerms().getDaysInYear() == null ? 365 : v.getLoanTerms().getDaysInYear(),
                r.type() == RestructureType.MORATORIUM_PRINCIPAL ? moratorium : 0, r.type() == RestructureType.MORATORIUM_FULL ? moratorium * periodDays : 0,
                today, List.of(), scale));
        BigDecimal carriedInterest = r.capitaliseArrears() ? BigDecimal.ZERO : interest, carriedPenalties = r.waivePenalties() ? BigDecimal.ZERO : penalties;
        // rows with anything paid stay as history (a partly paid one shrinks to what was paid): the new plan is numbered after them
        int first = schedule.stream().filter(i -> i.getPrincipalPaid().add(i.getInterestPaid()).add(i.getFeePaid()).add(i.getPenaltyPaid()).signum() > 0)
                .mapToInt(LoanInstalment::getNumber).max().orElse(0) + 1;
        List<Row> rows = new ArrayList<>();
        for (int k = 0; k < s.lines().size(); k++) {
            ScheduleCalculator.Line l = s.lines().get(k);
            BigDecimal in = k == 0 ? l.interest().add(carriedInterest) : l.interest(), f = k == 0 ? l.fees().add(fees) : l.fees(), pen = k == 0 ? carriedPenalties : BigDecimal.ZERO;
            rows.add(new Row(first + k, l.dueDate(), l.principal(), in, f, pen, l.principal().add(in).add(f).add(pen)));
        }
        List<Row> old = open.stream().map(i -> new Row(i.getNumber(), i.getDueDate(), i.principalOutstanding(), i.interestOutstanding(), i.feeOutstanding(),
                i.penaltyOutstanding(), i.totalOutstanding())).toList();
        Simulation sim = new Simulation(principal, interest, fees, penalties, newPrincipal, rate, tenure, old, rows,
                old.stream().map(Row::total).reduce(BigDecimal.ZERO, BigDecimal::add), rows.stream().map(Row::total).reduce(BigDecimal.ZERO, BigDecimal::add),
                old.stream().map(Row::total).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO),
                rows.stream().skip(r.type() == RestructureType.MORATORIUM_FULL || r.type() == RestructureType.MORATORIUM_PRINCIPAL ? moratorium : 0)
                        .map(Row::total).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO));
        return new Plan(sim, quote, s, carriedInterest, fees, carriedPenalties, recognised, suspended);
    }

    private void apply(Loan loan, LoanRestructure x, UUID actorId) {
        LocalDate today = LocalDate.now();
        Request r = new Request(x.getType(), x.getReason(), x.getEvidenceFileId(), x.getNewTenure(), x.getNewRate(), x.getMoratoriumPeriods(), x.isCapitaliseArrears(),
                x.isWaivePenalties());
        Plan p = plan(loan, r, today, x.isRegulatoryRelief()); // recomputed today: the agreed terms, today's balances
        VersionResponse v = productCatalog.getVersion(loan.getTenantId(), loan.getProductVersionId());
        List<LoanInstalment> schedule = instalmentRepository.findByLoanIdOrderByNumber(loan.getId());
        int oldVersion = Optional.ofNullable(loan.getScheduleVersion()).orElse(1);
        snapshot(loan, schedule, oldVersion, "BEFORE_RESTRUCTURE");

        // what is paid stays as history; the unpaid rest of each instalment moves into the new plan
        List<LoanInstalment> drop = new ArrayList<>();
        for (LoanInstalment i : schedule) {
            if (i.totalOutstanding().signum() == 0) continue;
            i.setPrincipalDue(i.getPrincipalPaid());
            i.setInterestDue(i.getInterestPaid());
            i.setFeeDue(i.getFeePaid());
            i.setPenaltyDue(i.getPenaltyPaid());
            i.setInterestRecognised(BigDecimal.ZERO);
            i.setInterestSuspended(BigDecimal.ZERO);
            i.setFeeAmortisation(i.getFeeAmortised());
            if (i.getPrincipalPaid().add(i.getInterestPaid()).add(i.getFeePaid()).add(i.getPenaltyPaid()).signum() == 0) drop.add(i);
            else i.refreshStatus(today);
        }
        instalmentRepository.deleteAll(drop);
        instalmentRepository.saveAll(schedule.stream().filter(i -> !drop.contains(i)).toList());
        instalmentRepository.flush(); // the deletes go before the new rows reuse their numbers (Hibernate inserts first otherwise)

        List<LoanInstalment> rows = new ArrayList<>();
        for (Row row : p.simulation().newSchedule()) {
            LoanInstalment i = new LoanInstalment();
            i.setLoanId(loan.getId());
            i.setNumber(row.number());
            i.setDueDate(row.dueDate());
            i.setPrincipalDue(row.principal());
            i.setInterestDue(row.interest());
            i.setFeeDue(row.fees());
            i.setPenaltyDue(row.penalties());
            i.setStatus(InstalmentStatus.PENDING);
            rows.add(i);
        }
        LoanInstalment first = rows.get(0);
        if (!x.isCapitaliseArrears()) { // the overdue interest already on the books stays receivable, now on the first new instalment
            first.setInterestRecognised(p.recognised());
            first.setInterestSuspended(p.suspended());
        } else {
            // Dr portfolio; Cr interest receivable (recognised) and interest income (earned since the last due date, not yet recognised)
            BigDecimal capitalised = p.simulation().newPrincipal().subtract(p.simulation().principalOutstanding());
            book.post(loan, "LOAN_RESTRUCTURE:" + x.getId(), "LOAN_INTEREST_CAPITALISED", "Overdue interest capitalised on restructure of", today, List.of(
                    book.debit(loan, book.gl(v, GlRole.LOAN_PORTFOLIO), capitalised),
                    book.credit(loan, book.gl(v, GlRole.INTEREST_RECEIVABLE), p.recognised()),
                    book.credit(loan, book.gl(v, GlRole.INTEREST_INCOME), capitalised.subtract(p.recognised()))), actorId);
        }
        // deferred fees left are spread again at the effective rate of the new plan (BP-55)
        BigDecimal deferredLeft = loan.getDeferredFees().subtract(loan.getDeferredReleased());
        if (deferredLeft.signum() > 0) {
            EirSchedule.Result eir = EirSchedule.compute(p.simulation().newPrincipal(), deferredLeft, rows.stream().map(LoanInstalment::getPrincipalDue).toList(),
                    rows.stream().map(LoanInstalment::getInterestDue).toList(), LoanBook.round(BigDecimal.ONE, loan.getCurrency()).scale());
            for (int k = 0; k < rows.size(); k++) rows.get(k).setFeeAmortisation(eir.release().get(k));
            if (eir.periodicRate() != null) loan.setEirRate(eir.periodicRate());
        }
        rows.forEach(i -> i.refreshStatus(today));
        instalmentRepository.saveAll(rows);
        List<LoanInstalment> now = instalmentRepository.findByLoanIdOrderByNumber(loan.getId());
        snapshot(loan, now, oldVersion + 1, "RESTRUCTURE");

        LendingRules rules = rules(loan.getTenantId());
        loan.setRate(x.getNewRate());
        loan.setTenure(x.getNewTenure());
        loan.setMaturityDate(rows.get(rows.size() - 1).getDueDate());
        loan.setScheduleVersion(oldVersion + 1);
        x.setAppliedOn(today);
        x.setOldVersion(oldVersion);
        x.setNewVersion(oldVersion + 1);
        if (x.isRegulatoryRelief()) { // declared relief: a new schedule, not a restructure for counting or classification
            loan.setDpd(LoanBook.dpd(now, today));
            loanRepository.save(loan);
            log.info("LOAN_RELIEF_APPLIED {}: {} for {} period(s)", loan.getLoanNo(), x.getType(), x.getMoratoriumPeriods());
            return;
        }
        loan.setRestructured(true);
        loan.setRestructureCount(Optional.ofNullable(loan.getRestructureCount()).orElse(0) + 1);
        loan.setRestructuredOn(today);
        // classed at least as badly as at restructure until cured (regulator's rule); a second restructure keeps the worse floor
        loan.setClassificationFloorDpd(Math.max(loan.getDpd(), Optional.ofNullable(loan.getClassificationFloorDpd()).orElse(0)));
        loan.setOnTimeSinceRestructure(0);
        loan.setDpd(LoanBook.dpd(now, today));
        loanRepository.save(loan);
        eventPublisher.publishEvent(new LoanEvent(LoanEvent.Type.LOAN_RESTRUCTURED, loan.getTenantId(), loan.getId(), loan.getLoanNo(), loan.getCustomerId(),
                p.simulation().newPrincipal(), actorId));
        log.info("LOAN_RESTRUCTURED {}: {} over {} instalments at {}%, cure after {} on-time payments", loan.getLoanNo(), x.getType(), x.getNewTenure(),
                x.getNewRate(), rules.getCureOnTimePayments());
    }

    /**
     * One loan of an approved bulk moratorium (BP-24 trigger "disaster/seasonal event"): planned and applied at once,
     * the batch's maker and checker standing for the request and the approval; the borrower is told by SMS.
     */
    public LoanRestructure applyBatch(Loan loan, RestructureType type, int periods, String reason, UUID evidenceFileId, UUID batchId, boolean relief,
                               UUID requestedBy, UUID approvedBy) {
        if (restructureRepository.existsByTenantIdAndLoanIdAndStatusIn(loan.getTenantId(), loan.getId(),
                EnumSet.of(LoanRestructure.Status.PENDING_ACCEPTANCE, LoanRestructure.Status.PENDING_APPROVAL))) {
            throw new AfriException("a restructure is already in progress", ResponseEnum.VALIDATION_ERROR);
        }
        LocalDate today = LocalDate.now();
        int remaining = (int) instalmentRepository.findByLoanIdOrderByNumber(loan.getId()).stream()
                .filter(i -> i.getDueDate().isAfter(today) && i.totalOutstanding().signum() > 0).count();
        // a full moratorium moves the first payment out by the periods; an interest-only one adds them to the instalments left
        Request r = new Request(type, reason, evidenceFileId, Math.max(remaining, 1) + (type == RestructureType.MORATORIUM_PRINCIPAL ? periods : 0), null, periods,
                false, false);
        Plan p = plan(loan, r, today, relief);
        LoanRestructure x = new LoanRestructure();
        x.setTenantId(loan.getTenantId());
        x.setLoanId(loan.getId());
        x.setLoanNo(loan.getLoanNo());
        x.setType(type);
        x.setReason(reason);
        x.setEvidenceFileId(evidenceFileId);
        x.setNewTenure(p.simulation().tenure());
        x.setNewRate(p.simulation().rate());
        x.setMoratoriumPeriods(periods);
        x.setSimulation(JSON.writeValueAsString(p.simulation()));
        x.setOldTotalPayable(p.simulation().oldTotal());
        x.setNewTotalPayable(p.simulation().newTotal());
        x.setBatchId(batchId);
        x.setRegulatoryRelief(relief);
        x.setAcceptedWith("BULK_RELIEF");
        x.setAcceptedAt(LocalDateTime.now());
        x.setCreatedBy(requestedBy);
        x = restructureRepository.save(x);
        x.setAddendumSha256(tz.com.microfinace.documentGeneration.services.LoanOfferService.sha256(render(loan, x)));
        apply(loan, x, approvedBy);
        x.setStatus(LoanRestructure.Status.APPLIED);
        x.setApprovedBy(approvedBy);
        x.setApprovedAt(LocalDateTime.now());
        x = restructureRepository.save(x);
        CustomerContactView c = customerService.getContact(loan.getTenantId(), loan.getCustomerId());
        if (c.phone() != null && !c.phone().isBlank() && sms.configured()) {
            Simulation s = p.simulation();
            Row next = s.newSchedule().stream().filter(row -> row.total().signum() > 0).findFirst().orElse(s.newSchedule().get(0));
            sms.send(c.phone(), "sw".equals(c.preferredLanguage())
                    ? "Mkopo " + loan.getLoanNo() + ": marejesho yamesitishwa kwa vipindi " + periods + " (" + reason + "). Rejesho linalofuata " + next.dueDate() + ", "
                    + loan.getCurrency() + " " + money(next.total()) + ". Unaweza kuendelea kulipa kama kawaida. Nyongeza " + reference(x) + "."
                    : "Loan " + loan.getLoanNo() + ": repayments are paused for " + periods + " period(s) (" + reason + "). Next payment " + next.dueDate() + ", "
                    + loan.getCurrency() + " " + money(next.total()) + ". You may keep paying as before. Addendum " + reference(x) + ".");
        }
        return x;
    }

    private void snapshot(Loan loan, List<LoanInstalment> schedule, int version, String reason) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (LoanInstalment i : schedule) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("number", i.getNumber());
            m.put("dueDate", i.getDueDate().toString());
            m.put("principalDue", i.getPrincipalDue());
            m.put("interestDue", i.getInterestDue());
            m.put("feeDue", i.getFeeDue());
            m.put("penaltyDue", i.getPenaltyDue());
            m.put("principalPaid", i.getPrincipalPaid());
            m.put("interestPaid", i.getInterestPaid());
            m.put("feePaid", i.getFeePaid());
            m.put("penaltyPaid", i.getPenaltyPaid());
            m.put("status", i.getStatus().name());
            rows.add(m);
        }
        LoanScheduleVersion s = new LoanScheduleVersion();
        s.setLoanId(loan.getId());
        s.setVersionNo(version);
        s.setReason(reason);
        s.setRows(JSON.writeValueAsString(rows));
        if (versionRepository.findByLoanIdOrderByVersionNo(loan.getId()).stream().noneMatch(x -> x.getVersionNo() == version)) versionRepository.save(s);
    }

    private LoanRestructure accepted(LoanRestructure x, String with, UUID fileId) {
        x.setAcceptedAt(LocalDateTime.now());
        x.setAcceptedWith(with);
        x.setSignedFileId(fileId);
        x.setStatus(LoanRestructure.Status.PENDING_APPROVAL);
        return restructureRepository.save(x);
    }

    private LoanRestructure inStatus(UUID id, LoanRestructure.Status status, AuthContext ctx) {
        LoanRestructure x = restructureRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Restructure not found", ResponseEnum.NOT_FOUND));
        if (x.getStatus() != status) throw new AfriException("The restructure is " + x.getStatus(), ResponseEnum.VALIDATION_ERROR);
        return x;
    }

    private Loan active(UUID loanId, AuthContext ctx) {
        Loan loan = loanRepository.findByIdAndTenantId(loanId, requireTenant(ctx)).orElseThrow(() -> new AfriException("Loan not found", ResponseEnum.NOT_FOUND));
        if (loan.getStatus() != LoanStatus.ACTIVE) throw new AfriException("Loan " + loan.getLoanNo() + " is " + loan.getStatus(), ResponseEnum.VALIDATION_ERROR);
        return loan;
    }

    private static BigDecimal sum(List<LoanInstalment> s, java.util.function.Function<LoanInstalment, BigDecimal> f) {
        return s.stream().map(f).map(x -> x == null ? BigDecimal.ZERO : x).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static String money(BigDecimal v) {
        return String.format("%,.0f", v.setScale(0, RoundingMode.HALF_UP));
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
