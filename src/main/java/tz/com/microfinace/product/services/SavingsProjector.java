package tz.com.microfinace.product.services;

import tz.com.microfinace.product.entities.InterestPostingFrequency;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Month-by-month illustration of a savings product (BP-15): interest accrues monthly on the balance, is credited on the
 * posting months (or at the end) less withholding tax. Real accounts accrue daily at end-of-day; this is for disclosure.
 */
public final class SavingsProjector {
    private static final MathContext MC = MathContext.DECIMAL64;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal TWELVE = BigDecimal.valueOf(12);

    private SavingsProjector() {
    }

    public record Month(int month, BigDecimal deposit, BigDecimal interestAccrued, BigDecimal interestPosted, BigDecimal tax,
                        BigDecimal balance) {
    }

    public record Projection(List<Month> months, BigDecimal totalDeposited, BigDecimal totalInterest, BigDecimal totalTax,
                             BigDecimal finalBalance, BigDecimal effectiveYield) {
    }

    /** The opening deposit counts as month 1's deposit; the monthly contribution is added from month 2. */
    public static Projection project(BigDecimal opening, BigDecimal monthlyContribution, int months, BigDecimal annualRate,
                                     InterestPostingFrequency posting, BigDecimal taxRate, int scale) {
        BigDecimal contribution = monthlyContribution == null ? BigDecimal.ZERO : monthlyContribution;
        BigDecimal tax = taxRate == null ? BigDecimal.ZERO : taxRate;
        BigDecimal monthlyRate = annualRate.divide(HUNDRED, MC).divide(TWELVE, MC);
        List<Month> rows = new ArrayList<>();
        BigDecimal balance = BigDecimal.ZERO, accrued = BigDecimal.ZERO, deposited = BigDecimal.ZERO;
        BigDecimal totalInterest = BigDecimal.ZERO, totalTax = BigDecimal.ZERO, depositMonths = BigDecimal.ZERO;
        for (int m = 1; m <= months; m++) {
            BigDecimal deposit = m == 1 ? opening : contribution;
            balance = balance.add(deposit);
            deposited = deposited.add(deposit);
            depositMonths = depositMonths.add(deposited);
            BigDecimal interest = balance.multiply(monthlyRate, MC).setScale(scale, RoundingMode.HALF_UP);
            accrued = accrued.add(interest);
            BigDecimal posted = BigDecimal.ZERO, withheld = BigDecimal.ZERO;
            boolean postingMonth = posting.months() > 0 && m % posting.months() == 0;
            if (postingMonth || m == months) {
                posted = accrued;
                withheld = posted.multiply(tax, MC).divide(HUNDRED, MC).setScale(scale, RoundingMode.HALF_UP);
                balance = balance.add(posted).subtract(withheld);
                totalInterest = totalInterest.add(posted);
                totalTax = totalTax.add(withheld);
                accrued = BigDecimal.ZERO;
            }
            rows.add(new Month(m, deposit, interest, posted, withheld, balance));
        }
        // Net interest per year as a percentage of the average money deposited (simple, for disclosure)
        BigDecimal averageDeposited = depositMonths.divide(BigDecimal.valueOf(months), MC);
        BigDecimal yield = averageDeposited.signum() == 0 ? BigDecimal.ZERO
                : totalInterest.subtract(totalTax).multiply(TWELVE, MC).divide(BigDecimal.valueOf(months), MC)
                .multiply(HUNDRED, MC).divide(averageDeposited, MC).setScale(2, RoundingMode.HALF_UP);
        return new Projection(rows, deposited, totalInterest, totalTax, balance, yield);
    }
}
