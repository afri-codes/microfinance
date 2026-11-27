package tz.com.microfinace.loans.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.cash.services.TellerCash;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.loans.dto.PayoffQuote;
import tz.com.microfinace.loans.entities.*;
import tz.com.microfinace.loans.repositories.LoanSettingsRepository;
import tz.com.microfinace.loans.repositories.LoanTransactionRepository;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.*;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Loan arithmetic and bookkeeping shared by the loan services: allocation of payments (BP-23), payoff quotes (BP-26),
 * days past due, channel accounts and journals.
 */
@Component
@RequiredArgsConstructor
public class LoanBook {
    static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    /** Savings offset clearing (BP-28 step 6): the savings debit and the loan repayment meet here and net to zero. */
    public static final String OFFSET_CLEARING = "2450";
    /** Refinance clearing (BP-25): the new loan's payout pays the old loan's settlement here; nets to zero. */
    public static final String REFINANCE_CLEARING = "2460";
    /** Group meeting collections (BP-32): in from the teller or bank once, out to each member's loan and savings. */
    public static final String GROUP_MEETING_CLEARING = "2480";
    /** Cash officers collected in the field and have not yet handed over (BP-31). */
    public static final String FIELD_CASH = "1160";
    /** What the institution owes its banking agents in e-float (BP-73). */
    public static final String AGENT_FLOAT = "2490";
    /** Payouts sent on a rail and not yet settled by the scheme (BP-58). */
    public static final String OUTBOUND_CLEARING = "2495";
    /** Disbursements sent to a wallet by the system wait here until the provider confirms (BP-22). */
    public static final String MOBILE_PAYOUT_CLEARING = "2496";
    /** Owed to value-chain input suppliers for inputs delivered to farmers (BP-70). */
    public static final String SUPPLIER_PAYABLE = "2497";
    /** Assets the institution bought for a Murabaha sale, until sold to the customer (BP-67). */
    public static final String MURABAHA_ASSETS = "1360";
    /** Owed to BNPL merchants for purchases financed and not yet settled (BP-69). */
    public static final String MERCHANT_PAYABLE = "2498";
    /** Remittances received from a partner and not yet credited (held for data or screening, BP-59). */
    public static final String REMITTANCES_AWAITING = "2499";
    /** What the institution owes the card processor for card payments cleared and not yet settled (E-44). */
    public static final String CARD_SETTLEMENT = "2494";
    /** Insurance premiums collected on loans and not yet remitted to the insurer (BP-45). */
    public static final String INSURANCE_PAYABLE = "2500";
    static final LoanSettings DEFAULTS = new LoanSettings(null, null, BigDecimal.valueOf(40), 14, "1120", "1140", "1130");

    private final LoanSettingsRepository settingsRepository;
    private final LoanTransactionRepository transactionRepository;
    private final PostingService postingService;
    private final TellerCash tellerCash;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.payments.services.MobilePayouts mobilePayouts;

    public LoanSettings settings(UUID tenantId) {
        return settingsRepository.findByTenantId(tenantId).orElse(DEFAULTS);
    }

    /** Deferred fee income (BP-55): the product's mapping, or the default chart's 2700. */
    public String deferredFeeAccount(VersionResponse v) {
        String code = v.getGlMappings() == null ? null : v.getGlMappings().get(GlRole.DEFERRED_FEE_INCOME);
        return code != null ? code : "2700";
    }

    /** Releases deferred fees as interest income (EIR, BP-55): Dr deferred fee income; Cr interest income. */
    public void releaseDeferred(Loan loan, VersionResponse v, BigDecimal amount, String sourceEventId, String description, java.time.LocalDate date,
                                java.util.UUID actorId) {
        if (amount == null || amount.signum() <= 0) return;
        post(loan, sourceEventId, "LOAN_EIR_RELEASE", description, date, List.of(debit(loan, deferredFeeAccount(v), amount),
                credit(loan, gl(v, GlRole.INTEREST_INCOME), amount)), actorId);
        loan.setDeferredReleased(loan.getDeferredReleased().add(amount));
    }

    /**
     * EIR after a payment ahead of the schedule, or the reversal of one (BP-55, IFRS 9 B5.4.6): cash flows received
     * early are no longer expected, so each instalment not yet due has released the part of its EIR fee share that
     * matches the part of its principal and interest received; the difference goes to interest income at once (or back
     * from it after a reversal). Policy RELEASE releases everything left instead. Its due date releases the rest.
     *
     * @return the amount released now; negative when fees were deferred again
     */
    public BigDecimal remeasureDeferred(Loan loan, List<LoanInstalment> schedule, VersionResponse v, LocalDate on, String sourceEventId,
                                        UUID actorId) {
        if (loan.getDeferredFees() == null || loan.getDeferredFees().signum() <= 0) return BigDecimal.ZERO;
        LocalDate processed = loan.getLastProcessedDate() != null && loan.getLastProcessedDate().isAfter(on) ? loan.getLastProcessedDate() : on;
        boolean all = settings(loan.getTenantId()).getEirPrepayment() == EirPrepayment.RELEASE;
        int scale = round(BigDecimal.ONE, loan.getCurrency()).scale();
        BigDecimal release = BigDecimal.ZERO;
        for (LoanInstalment i : schedule) {
            if (!i.getDueDate().isAfter(processed) || i.getFeeAmortisation().signum() == 0) continue;
            BigDecimal due = i.getPrincipalDue().add(i.getInterestDue());
            BigDecimal received = i.getPrincipalPaid().add(i.getInterestPaid());
            BigDecimal target = all ? i.getFeeAmortisation()
                    : due.signum() == 0 ? BigDecimal.ZERO
                    : i.getFeeAmortisation().multiply(received.min(due), MathContext.DECIMAL64).divide(due, scale, RoundingMode.HALF_UP);
            BigDecimal change = target.subtract(i.getFeeAmortised());
            if (change.signum() == 0) continue;
            i.setFeeAmortised(target);
            release = release.add(change);
        }
        if (release.signum() > 0) {
            post(loan, sourceEventId, "LOAN_EIR_REMEASURED", "Deferred fees released after early payment on", on,
                    List.of(debit(loan, deferredFeeAccount(v), release), credit(loan, gl(v, GlRole.INTEREST_INCOME), release)), actorId);
        } else if (release.signum() < 0) {
            BigDecimal back = release.negate();
            post(loan, sourceEventId, "LOAN_EIR_REMEASURED", "Fees deferred again after a reversed payment on", on,
                    List.of(debit(loan, gl(v, GlRole.INTEREST_INCOME), back), credit(loan, deferredFeeAccount(v), back)), actorId);
        }
        loan.setDeferredReleased(loan.getDeferredReleased().add(release));
        return release;
    }

    public String gl(VersionResponse v, GlRole role) {
        String code = v.getGlMappings() == null ? null : v.getGlMappings().get(role);
        if (code == null) {
            throw new AfriException("Product " + v.getProductCode() + " has no " + role + " account", ResponseEnum.VALIDATION_ERROR);
        }
        return code;
    }

    // ---------------------------------------------------------------- Islamic finance (BP-67)

    public static IslamicContractType islamic(VersionResponse v) {
        return v == null || v.getSharia() == null ? null : v.getSharia().getContractType();
    }

    /** Where late charges paid go: the charity fund for an Islamic product (never income), penalty income otherwise. */
    public String penaltyAccount(VersionResponse v) {
        return gl(v, islamic(v) != null ? GlRole.CHARITY_FUND : GlRole.PENALTY_INCOME);
    }

    /** Murabaha profit of the schedule not yet earned: per instalment, what is neither paid nor recognised. */
    public static BigDecimal unearnedProfit(List<LoanInstalment> schedule) {
        return schedule.stream().map(i -> i.getInterestDue().subtract(i.getInterestPaid()).subtract(i.getInterestRecognised()).max(BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * Keeps a Murabaha's receivable at the sale price still owed (BP-67 step 6): the profit not yet earned is carried in
     * the receivable against deferred profit. Earning it (due date or early payment) and giving it up (rebate, write-off,
     * closure) move the difference: Dr profit receivable; Cr deferred profit, or the reverse. No interest accrues.
     */
    public void syncDeferredProfit(Loan loan, VersionResponse v, List<LoanInstalment> schedule, LocalDate date, UUID actorId) {
        if (islamic(v) != IslamicContractType.MURABAHA) return;
        BigDecimal target = loan.getStatus() == LoanStatus.ACTIVE ? unearnedProfit(schedule) : BigDecimal.ZERO;
        BigDecimal change = target.subtract(loan.getDeferredProfit());
        if (change.signum() == 0) return;
        String receivable = gl(v, GlRole.INTEREST_RECEIVABLE), deferred = gl(v, GlRole.DEFERRED_PROFIT);
        BigDecimal amount = change.abs();
        post(loan, "MURABAHA_DEFERRED:" + loan.getId() + ":" + UUID.randomUUID(), change.signum() > 0 ? "MURABAHA_PROFIT_DEFERRED" : "MURABAHA_PROFIT_RELEASED",
                change.signum() > 0 ? "Murabaha profit sold, not yet earned," : "Murabaha deferred profit earned or given up,", date,
                change.signum() > 0 ? List.of(debit(loan, receivable, amount), credit(loan, deferred, amount))
                        : List.of(debit(loan, deferred, amount), credit(loan, receivable, amount)), actorId);
        loan.setDeferredProfit(target);
    }

    // ---------------------------------------------------------------- channels

    /** The ledger account money moves through; cash goes through the teller's till once the institution uses tills. */
    public record ChannelLeg(String accountCode, UUID branchId, TellerCash.TillUse till) {
    }

    public ChannelLeg channel(UUID tenantId, UUID loanBranch, Channel channel, UUID tellerId, boolean cashIn, BigDecimal amount, String currency) {
        LoanSettings s = settings(tenantId);
        return switch (channel) {
            case CASH -> tellerCash.prepare(tenantId, tellerId, cashIn, amount, currency)
                    .map(t -> new ChannelLeg(t.accountCode(), t.branchId(), t))
                    .orElseGet(() -> new ChannelLeg(s.getCashAccountCode(), loanBranch, null));
            case MOBILE_MONEY -> new ChannelLeg(!cashIn && mobilePayouts != null && mobilePayouts.enabled() ? MOBILE_PAYOUT_CLEARING : s.getMobileMoneyAccountCode(),
                    loanBranch, null);
            case BANK -> new ChannelLeg(s.getBankAccountCode(), loanBranch, null);
            case SAVINGS_OFFSET -> new ChannelLeg(OFFSET_CLEARING, loanBranch, null);
            case REFINANCE -> new ChannelLeg(REFINANCE_CLEARING, loanBranch, null);
            case GROUP_MEETING -> new ChannelLeg(GROUP_MEETING_CLEARING, loanBranch, null);
            case FIELD_CASH -> new ChannelLeg(FIELD_CASH, loanBranch, null);
            case AGENT -> new ChannelLeg(AGENT_FLOAT, loanBranch, null);
            case RAIL -> new ChannelLeg(OUTBOUND_CLEARING, loanBranch, null);
            case VALUE_CHAIN -> new ChannelLeg(SUPPLIER_PAYABLE, loanBranch, null);
            case ISLAMIC_ASSET -> new ChannelLeg(MURABAHA_ASSETS, loanBranch, null);
            case MERCHANT -> new ChannelLeg(MERCHANT_PAYABLE, loanBranch, null);
            case REMITTANCE -> new ChannelLeg(REMITTANCES_AWAITING, loanBranch, null);
        };
    }

    public void recordCash(UUID tenantId, ChannelLeg leg, boolean cashIn, BigDecimal amount, LoanTransaction t, UUID actorId) {
        if (leg.till() != null) {
            tellerCash.record(tenantId, leg.till(), cashIn, amount, t.getId().toString(), t.getType() + " " + t.getTransactionNo(), actorId);
        }
    }

    public UUID post(Loan loan, String sourceEventId, String eventType, String description, LocalDate date, List<PostingService.Line> lines, UUID actorId) {
        List<PostingService.Line> nonZero = lines.stream()
                .filter(l -> (l.debit() != null && l.debit().signum() > 0) || (l.credit() != null && l.credit().signum() > 0)).toList();
        if (nonZero.isEmpty()) return null;
        return postingService.post(new PostingService.Posting(loan.getTenantId(), sourceEventId, eventType, date, description + " " + loan.getLoanNo(),
                loan.getCurrency(), nonZero, actorId)).getId();
    }

    public PostingService.Line debit(Loan loan, String code, BigDecimal amount) {
        return new PostingService.Line(code, loan.getBranchId(), amount, null, loan.getProductId(), loan.getCustomerId(), null);
    }

    public PostingService.Line credit(Loan loan, String code, BigDecimal amount) {
        return new PostingService.Line(code, loan.getBranchId(), null, amount, loan.getProductId(), loan.getCustomerId(), null);
    }

    public PostingService.Line channelLine(Loan loan, ChannelLeg leg, BigDecimal amount, boolean debit) {
        return new PostingService.Line(leg.accountCode(), leg.branchId(), debit ? amount : null, debit ? null : amount, loan.getProductId(),
                loan.getCustomerId(), null);
    }

    public LoanTransaction newTransaction(Loan loan, LoanTransactionType type, BigDecimal amount, Channel channel, LocalDate date, UUID actorId) {
        LoanTransaction t = new LoanTransaction();
        t.setTenantId(loan.getTenantId());
        t.setLoanId(loan.getId());
        t.setTransactionNo(DocumentNumbers.next("LT", no -> transactionRepository.existsByTenantIdAndTransactionNo(loan.getTenantId(), no)));
        t.setType(type);
        t.setAmount(amount);
        t.setChannel(channel);
        t.setBusinessDate(date);
        t.setStatus(LoanTransactionStatus.POSTED);
        t.setCreatedBy(actorId);
        return t;
    }

    // ---------------------------------------------------------------- allocation

    /**
     * Spreads a payment over the schedule: oldest instalment first and, within an instalment, the product's order
     * (default penalties, fees, interest, principal). Later instalments are paid in advance when money is left.
     */
    public List<LoanAllocation> allocate(List<LoanInstalment> schedule, BigDecimal amount, List<AllocationComponent> order, LocalDate on) {
        List<AllocationComponent> components = order == null || order.isEmpty()
                ? List.of(AllocationComponent.PENALTIES, AllocationComponent.FEES, AllocationComponent.INTEREST, AllocationComponent.PRINCIPAL) : order;
        BigDecimal left = amount;
        List<LoanAllocation> out = new ArrayList<>();
        for (LoanInstalment i : schedule) {
            if (left.signum() == 0) break;
            if (i.totalOutstanding().signum() == 0) continue;
            LoanAllocation a = new LoanAllocation();
            a.setInstalmentId(i.getId());
            for (AllocationComponent c : components) {
                BigDecimal outstanding = switch (c) {
                    case PENALTIES -> i.penaltyOutstanding();
                    case FEES -> i.feeOutstanding();
                    case INTEREST -> i.interestOutstanding();
                    case PRINCIPAL -> i.principalOutstanding();
                };
                BigDecimal take = outstanding.min(left);
                if (take.signum() <= 0) continue;
                left = left.subtract(take);
                switch (c) {
                    case PENALTIES -> { a.setPenalty(take); i.setPenaltyPaid(i.getPenaltyPaid().add(take)); }
                    case FEES -> { a.setFee(take); i.setFeePaid(i.getFeePaid().add(take)); }
                    case INTEREST -> {
                        // Interest already taken to the receivable clears it; interest paid before it fell due is income now
                        BigDecimal fromReceivable = take.min(i.getInterestRecognised());
                        // suspended interest (non-performing loan) becomes income only when paid
                        BigDecimal fromSuspense = fromReceivable.min(i.getInterestSuspended());
                        a.setInterest(take);
                        a.setInterestBeforeDue(take.subtract(fromReceivable));
                        a.setInterestFromSuspense(fromSuspense);
                        i.setInterestRecognised(i.getInterestRecognised().subtract(fromReceivable));
                        i.setInterestSuspended(i.getInterestSuspended().subtract(fromSuspense));
                        i.setInterestPaid(i.getInterestPaid().add(take));
                    }
                    case PRINCIPAL -> { a.setPrincipal(take); i.setPrincipalPaid(i.getPrincipalPaid().add(take)); }
                }
            }
            i.refreshStatus(on);
            out.add(a);
        }
        if (left.signum() > 0) {
            throw new AfriException("The payment is more than the loan's balance", ResponseEnum.VALIDATION_ERROR);
        }
        return out;
    }

    /** Puts the schedule back as it was before the allocations. */
    public void unwind(List<LoanInstalment> schedule, List<LoanAllocation> allocations, LocalDate on) {
        Map<UUID, LoanInstalment> byId = new HashMap<>();
        schedule.forEach(i -> byId.put(i.getId(), i));
        for (LoanAllocation a : allocations) {
            LoanInstalment i = byId.get(a.getInstalmentId());
            i.setPrincipalPaid(i.getPrincipalPaid().subtract(a.getPrincipal()));
            i.setInterestPaid(i.getInterestPaid().subtract(a.getInterest()));
            i.setInterestRecognised(i.getInterestRecognised().add(a.getInterest().subtract(a.getInterestBeforeDue())));
            if (a.getInterestFromSuspense() != null) i.setInterestSuspended(i.getInterestSuspended().add(a.getInterestFromSuspense()));
            i.setFeePaid(i.getFeePaid().subtract(a.getFee()));
            i.setPenaltyPaid(i.getPenaltyPaid().subtract(a.getPenalty()));
            i.setInterestDue(i.getInterestDue().add(a.getInterestWaived()));
            i.setFeeDue(i.getFeeDue().add(a.getFeeWaived()));
            if (i.getStatus() == InstalmentStatus.WAIVED) i.setStatus(InstalmentStatus.PENDING);
            i.refreshStatus(on);
        }
    }

    // ---------------------------------------------------------------- settlement

    /** Per-instalment split of an early settlement, and the quote it adds up to. */
    public record Settlement(PayoffQuote quote, Map<UUID, BigDecimal> interestCharged, BigDecimal settlementTax) {
    }

    /**
     * Payoff on a date (BP-26): everything already due, the current period's interest up to today, and the principal
     * of later instalments; later interest and spread fees are not charged. Plus the product's early settlement fee.
     */
    public Settlement payoff(Loan loan, List<LoanInstalment> schedule, VersionResponse v, LocalDate on) {
        BigDecimal principal = BigDecimal.ZERO, interest = BigDecimal.ZERO, fees = BigDecimal.ZERO, penalties = BigDecimal.ZERO, waived = BigDecimal.ZERO;
        Map<UUID, BigDecimal> interestCharged = new HashMap<>();
        LocalDate previousDue = loan.getDisbursedOn();
        boolean currentSeen = false;
        for (LoanInstalment i : schedule) {
            principal = principal.add(i.principalOutstanding());
            penalties = penalties.add(i.penaltyOutstanding());
            if (!i.getDueDate().isAfter(on)) {
                interest = interest.add(i.interestOutstanding());
                fees = fees.add(i.feeOutstanding());
                interestCharged.put(i.getId(), i.getInterestDue());
            } else if (!currentSeen) {
                currentSeen = true;
                long period = Math.max(1, ChronoUnit.DAYS.between(previousDue, i.getDueDate()));
                long elapsed = Math.max(0, ChronoUnit.DAYS.between(previousDue, on));
                BigDecimal earned = round(i.getInterestDue().multiply(BigDecimal.valueOf(elapsed)).divide(BigDecimal.valueOf(period), MathContext.DECIMAL64),
                        loan.getCurrency()).max(i.getInterestPaid());
                interest = interest.add(earned.subtract(i.getInterestPaid()));
                waived = waived.add(i.getInterestDue().subtract(earned));
                interestCharged.put(i.getId(), earned);
            } else {
                waived = waived.add(i.interestOutstanding());
                interestCharged.put(i.getId(), i.getInterestPaid());
            }
            previousDue = i.getDueDate();
        }
        BigDecimal settlementFee = BigDecimal.ZERO, settlementTax = BigDecimal.ZERO;
        ProductFee fee = v.getFees() == null ? null : v.getFees().stream().filter(f -> f.getType() == FeeType.EARLY_SETTLEMENT).findFirst().orElse(null);
        if (fee != null) {
            BigDecimal base = round(fee.getBasis() == FeeBasis.PERCENT ? principal.multiply(fee.getValue()).divide(HUNDRED, MathContext.DECIMAL64) : fee.getValue(),
                    loan.getCurrency());
            BigDecimal tax = fee.getTaxRate() == null ? BigDecimal.ZERO : round(base.multiply(fee.getTaxRate()).divide(HUNDRED, MathContext.DECIMAL64), loan.getCurrency());
            settlementFee = base.add(tax);
            settlementTax = tax;
        }
        BigDecimal total = principal.add(interest).add(fees).add(penalties).add(settlementFee);
        return new Settlement(new PayoffQuote(on, principal, interest, fees, penalties, settlementFee, waived, total), interestCharged, settlementTax);
    }

    /** Days the oldest unpaid instalment is overdue on that date. */
    public static int dpd(List<LoanInstalment> schedule, LocalDate on) {
        return schedule.stream().filter(i -> i.totalOutstanding().signum() > 0 && i.getDueDate().isBefore(on))
                .map(i -> (int) ChronoUnit.DAYS.between(i.getDueDate(), on)).findFirst().orElse(0);
    }

    public static BigDecimal round(BigDecimal value, String currency) {
        int scale;
        try {
            scale = Math.max(0, Currency.getInstance(currency).getDefaultFractionDigits());
        } catch (IllegalArgumentException e) {
            scale = 2;
        }
        return value.setScale(scale, RoundingMode.HALF_UP);
    }
}
