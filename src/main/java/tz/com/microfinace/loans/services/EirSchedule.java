package tz.com.microfinace.loans.services;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Effective interest rate amortisation (BP-55, IFRS 9 5.4.1): the periodic rate that discounts the instalments
 * (principal and interest) to the amount lent net of the deferred fees; each period's income at that rate on the
 * amortised cost, less the contractual interest, is the deferred fee released. The last period takes the remainder.
 */
public final class EirSchedule {
    private static final MathContext MC = MathContext.DECIMAL64;

    private EirSchedule() {
    }

    /** @param release deferred fees released on each instalment, in order */
    public record Result(BigDecimal periodicRate, List<BigDecimal> release) {
    }

    /**
     * @param principal  amount lent
     * @param deferred   fees deferred (part of the yield)
     * @param principals principal due per instalment
     * @param interests  contractual interest per instalment
     * @param scale      currency decimals
     */
    public static Result compute(BigDecimal principal, BigDecimal deferred, List<BigDecimal> principals, List<BigDecimal> interests, int scale) {
        int n = principals.size();
        BigDecimal carrying = principal.subtract(deferred);
        if (deferred.signum() <= 0 || n == 0 || carrying.signum() <= 0) return new Result(null, zeros(n));
        List<BigDecimal> payments = new ArrayList<>();
        for (int k = 0; k < n; k++) payments.add(principals.get(k).add(interests.get(k)));
        // present value falls as the rate rises: bisection between 0 and 100% per period
        BigDecimal lo = BigDecimal.ZERO, hi = BigDecimal.ONE;
        for (int it = 0; it < 200; it++) {
            BigDecimal mid = lo.add(hi).divide(BigDecimal.valueOf(2), MC);
            if (pv(payments, mid).compareTo(carrying) > 0) lo = mid; else hi = mid;
        }
        BigDecimal rate = lo.add(hi).divide(BigDecimal.valueOf(2), MC);
        List<BigDecimal> release = new ArrayList<>();
        BigDecimal released = BigDecimal.ZERO, cost = carrying;
        for (int k = 0; k < n; k++) {
            BigDecimal income = cost.multiply(rate, MC);
            BigDecimal r = k == n - 1 ? deferred.subtract(released) : income.subtract(interests.get(k)).setScale(scale, RoundingMode.HALF_UP).max(BigDecimal.ZERO)
                    .min(deferred.subtract(released));
            release.add(r);
            released = released.add(r);
            cost = cost.add(income).subtract(payments.get(k));
        }
        return new Result(rate.setScale(12, RoundingMode.HALF_UP), release);
    }

    /** Present value one period before the first payment, at a periodic rate. */
    public static BigDecimal presentValue(List<BigDecimal> payments, BigDecimal rate) {
        return pv(payments, rate);
    }

    private static BigDecimal pv(List<BigDecimal> payments, BigDecimal rate) {
        BigDecimal pv = BigDecimal.ZERO, factor = BigDecimal.ONE, step = BigDecimal.ONE.add(rate);
        for (BigDecimal p : payments) {
            factor = factor.divide(step, MC);
            pv = pv.add(p.multiply(factor, MC));
        }
        return pv;
    }

    private static List<BigDecimal> zeros(int n) {
        List<BigDecimal> z = new ArrayList<>();
        for (int i = 0; i < n; i++) z.add(BigDecimal.ZERO);
        return z;
    }
}
