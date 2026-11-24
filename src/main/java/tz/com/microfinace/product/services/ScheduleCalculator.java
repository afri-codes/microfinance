package tz.com.microfinace.product.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import tz.com.microfinace.product.entities.*;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Loan arithmetic without side effects: repayment schedules for every interest method (FR-PRD-02) and the APR and
 * effective rate including fees (FR-PRD-06). Used by the product simulator and, later, by loan origination.
 */
public final class ScheduleCalculator {
    private static final MathContext MC = MathContext.DECIMAL64;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private ScheduleCalculator() {
    }

    /**
     * @param annualRate    nominal annual rate in percent
     * @param gracePeriods  leading instalments paying interest only (ignored for BALLOON, where all principal is at the end)
     * @param moratoriumDays days before the schedule starts; their interest is added to the first instalment
     * @param scale         decimals of the currency
     */
    public record Input(BigDecimal principal, int instalments, RepaymentFrequency frequency, InterestMethod method,
                        BigDecimal annualRate, int daysInYear, int gracePeriods, int moratoriumDays,
                        LocalDate disbursementDate, List<ProductFee> fees, int scale) {
    }

    public record Line(int number, LocalDate dueDate, BigDecimal principal, BigDecimal interest, BigDecimal fees,
                       BigDecimal balanceAfter) {
        public BigDecimal total() {
            return principal.add(interest).add(fees);
        }
    }

    /** A fee as charged on this loan: base amount and the tax on it. */
    public record FeeCharge(String code, FeeChargeTime chargeTime, BigDecimal base, BigDecimal tax) {
        public BigDecimal total() {
            return base.add(tax);
        }
    }

    public record Schedule(List<Line> lines, List<FeeCharge> feeCharges, BigDecimal upfrontFees, BigDecimal deductedFees,
                           BigDecimal netDisbursed, BigDecimal totalInterest, BigDecimal totalFees, BigDecimal apr,
                           BigDecimal effectiveRate) {
        public BigDecimal totalPayable() {
            return lines.stream().map(Line::total).reduce(BigDecimal.ZERO, BigDecimal::add);
        }
    }

    /**
     * Product options of a schedule (BP-22).
     * @param dueDates     moves a due date that falls on a weekend or holiday (identity: no change); interest stays as scheduled
     * @param stepUpPercent equal instalments rise by this much every {@code stepEvery} periods (DECLINING_EQUAL_INSTALMENT only)
     */
    public record Options(UnaryOperator<LocalDate> dueDates, BigDecimal stepUpPercent, int stepEvery) {
        public static final Options NONE = new Options(UnaryOperator.identity(), null, 0);

        boolean steps() {
            return stepUpPercent != null && stepUpPercent.signum() > 0 && stepEvery > 0;
        }
    }

    public static Schedule calculate(Input in) {
        return calculate(in, Options.NONE);
    }

    public static Schedule calculate(Input in, Options options) {
        Options o = options == null ? Options.NONE : options;
        BigDecimal p = in.principal();
        int n = in.instalments();
        if (p == null || p.signum() <= 0 || n < 1) {
            throw new AfriException("Amount and number of instalments must be positive", ResponseEnum.VALIDATION_ERROR);
        }
        InterestMethod method = in.method();
        int grace = method == InterestMethod.BALLOON ? 0 : Math.max(0, Math.min(in.gracePeriods(), n - 1));
        int amortising = n - grace;
        int scale = in.scale();
        int ppy = in.frequency().periodsPerYear();
        BigDecimal annual = in.annualRate().divide(HUNDRED, MC);
        BigDecimal periodRate = annual.divide(BigDecimal.valueOf(ppy), MC);
        BigDecimal daysInYear = BigDecimal.valueOf(in.daysInYear());
        LocalDate start = in.disbursementDate().plusDays(in.moratoriumDays());
        BigDecimal moratoriumInterest = method == InterestMethod.DAILY_ACCRUAL ? BigDecimal.ZERO
                : p.multiply(annual, MC).multiply(BigDecimal.valueOf(in.moratoriumDays()), MC).divide(daysInYear, MC);
        boolean stepping = o.steps() && method == InterestMethod.DECLINING_EQUAL_INSTALMENT;
        BigDecimal growth = stepping ? BigDecimal.ONE.add(o.stepUpPercent().divide(HUNDRED, MC)) : BigDecimal.ONE;
        BigDecimal annuity = stepping ? steppedAnnuity(p, periodRate, amortising, growth, o.stepEvery()) : annuity(p, periodRate, amortising);
        BigDecimal equalPrincipal = p.divide(BigDecimal.valueOf(amortising), MC);

        List<Line> lines = new ArrayList<>();
        BigDecimal balance = p;
        LocalDate previous = in.disbursementDate();
        for (int k = 1; k <= n; k++) {
            LocalDate due = o.dueDates().apply(in.frequency().dueDate(start, k));
            BigDecimal periodInterest = switch (method) {
                case FLAT -> p.multiply(periodRate, MC);
                case DAILY_ACCRUAL -> balance.multiply(annual, MC)
                        .multiply(BigDecimal.valueOf(ChronoUnit.DAYS.between(previous, due)), MC).divide(daysInYear, MC);
                default -> balance.multiply(periodRate, MC);
            };
            BigDecimal principal;
            if (k == n) {
                principal = balance;
            } else if (k <= grace || method == InterestMethod.BALLOON) {
                principal = BigDecimal.ZERO;
            } else if (method == InterestMethod.DECLINING_EQUAL_INSTALMENT) {
                BigDecimal instalment = stepping ? annuity.multiply(growth.pow((k - grace - 1) / o.stepEvery(), MC), MC) : annuity;
                principal = instalment.subtract(round(periodInterest, scale));
            } else {
                principal = equalPrincipal;
            }
            principal = round(principal, scale).max(BigDecimal.ZERO).min(balance);
            BigDecimal interest = round(k == 1 ? periodInterest.add(moratoriumInterest) : periodInterest, scale);
            balance = balance.subtract(principal);
            lines.add(new Line(k, due, principal, interest, BigDecimal.ZERO.setScale(scale), balance));
            previous = due;
        }

        List<FeeCharge> charges = new ArrayList<>();
        BigDecimal upfront = BigDecimal.ZERO, deducted = BigDecimal.ZERO, spread = BigDecimal.ZERO;
        for (ProductFee fee : in.fees() == null ? List.<ProductFee>of() : in.fees()) {
            if (fee.getChargeTime() == FeeChargeTime.ON_EVENT || fee.getChargeTime() == FeeChargeTime.MONTHLY) {
                continue; // contingent: not part of the cost of a loan repaid as agreed
            }
            BigDecimal base = round(fee.getBasis() == FeeBasis.PERCENT ? p.multiply(fee.getValue(), MC).divide(HUNDRED, MC) : fee.getValue(), scale);
            BigDecimal tax = round(fee.getTaxRate() == null ? BigDecimal.ZERO : base.multiply(fee.getTaxRate(), MC).divide(HUNDRED, MC), scale);
            FeeCharge charge = new FeeCharge(fee.getCode(), fee.getChargeTime(), base, tax);
            charges.add(charge);
            switch (fee.getChargeTime()) {
                case UPFRONT -> upfront = upfront.add(charge.total());
                case DEDUCTED_AT_DISBURSEMENT -> deducted = deducted.add(charge.total());
                default -> spread = spread.add(charge.total());
            }
        }
        if (spread.signum() > 0) {
            BigDecimal each = spread.divide(BigDecimal.valueOf(n), scale, RoundingMode.DOWN);
            for (int i = 0; i < n; i++) {
                Line l = lines.get(i);
                BigDecimal fee = i == n - 1 ? spread.subtract(each.multiply(BigDecimal.valueOf(n - 1))) : each;
                lines.set(i, new Line(l.number(), l.dueDate(), l.principal(), l.interest(), fee, l.balanceAfter()));
            }
        }

        BigDecimal net = p.subtract(upfront).subtract(deducted);
        if (net.signum() <= 0) {
            throw new AfriException("The fees taken at disbursement are as large as the loan", ResponseEnum.VALIDATION_ERROR);
        }
        BigDecimal totalInterest = lines.stream().map(Line::interest).reduce(BigDecimal.ZERO, BigDecimal::add);
        double periodic = periodicIrr(net.doubleValue(), lines.stream().mapToDouble(l -> l.total().doubleValue()).toArray());
        BigDecimal apr = BigDecimal.valueOf(periodic * ppy * 100).setScale(2, RoundingMode.HALF_UP);
        BigDecimal effective = BigDecimal.valueOf((Math.pow(1 + periodic, ppy) - 1) * 100).setScale(2, RoundingMode.HALF_UP);
        return new Schedule(lines, charges, upfront, deducted, net, totalInterest, upfront.add(deducted).add(spread), apr, effective);
    }

    /** Equal instalment A = P r (1+r)^n / ((1+r)^n - 1); P / n when the rate is zero. */
    static BigDecimal annuity(BigDecimal p, BigDecimal r, int n) {
        if (r.signum() == 0) {
            return p.divide(BigDecimal.valueOf(n), MC);
        }
        BigDecimal growth = BigDecimal.ONE.add(r).pow(n, MC);
        return p.multiply(r, MC).multiply(growth, MC).divide(growth.subtract(BigDecimal.ONE), MC);
    }

    /** First instalment of a stepped annuity: P = A0 * sum over j of g^floor((j-1)/m) / (1+r)^j. */
    static BigDecimal steppedAnnuity(BigDecimal p, BigDecimal r, int n, BigDecimal g, int m) {
        BigDecimal factor = BigDecimal.ZERO, discount = BigDecimal.ONE, step = BigDecimal.ONE.add(r);
        for (int j = 1; j <= n; j++) {
            discount = discount.divide(step, MC);
            factor = factor.add(g.pow((j - 1) / m, MC).multiply(discount, MC), MC);
        }
        return p.divide(factor, MC);
    }

    /** Rate per period at which the payments are worth what the customer actually received (bisection; payments fall as the rate rises). */
    static double periodicIrr(double received, double[] payments) {
        double paid = 0;
        for (double x : payments) paid += x;
        if (paid <= received) {
            return 0;
        }
        double lo = 0, hi = 1;
        while (presentValue(payments, hi) > received && hi < 1e6) {
            hi *= 2;
        }
        for (int i = 0; i < 200; i++) {
            double mid = (lo + hi) / 2;
            if (presentValue(payments, mid) > received) lo = mid;
            else hi = mid;
        }
        return (lo + hi) / 2;
    }

    private static double presentValue(double[] payments, double rate) {
        double pv = 0, factor = 1;
        for (double x : payments) {
            factor /= 1 + rate;
            pv += x * factor;
        }
        return pv;
    }

    static BigDecimal round(BigDecimal value, int scale) {
        return value.setScale(scale, RoundingMode.HALF_UP);
    }
}
