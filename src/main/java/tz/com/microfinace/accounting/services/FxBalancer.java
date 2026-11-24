package tz.com.microfinace.accounting.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.fxReference.services.FxRates;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Closes a cross-currency journal (BP-53 step 3): its lines are valued in the base currency as the ledger will value
 * them, and the difference (the institution's spread, or a loss) goes to FX gains or losses in the base currency.
 */
@Component
@RequiredArgsConstructor
public class FxBalancer {
    private final Ledger ledger;
    private final FxRates fxRates;
    private final GlAccountDirectory glAccountDirectory;

    /**
     * @param postingCurrency the currency of lines without one
     * @return the lines plus the balancing line (none when they already balance in base)
     */
    public List<PostingService.Line> balance(UUID tenantId, LocalDate date, String postingCurrency, List<PostingService.Line> lines, UUID branchId,
                                             UUID actorId) {
        String base = ledger.baseCurrency(tenantId);
        int scale = Ledger.scale(base);
        BigDecimal net = BigDecimal.ZERO;
        for (PostingService.Line l : lines) {
            String ccy = l.currency() != null ? l.currency() : postingCurrency;
            BigDecimal rate = ccy.equals(base) ? BigDecimal.ONE : fxRates.mid(date, ccy, base);
            net = net.add(value(l.debit(), rate, scale)).subtract(value(l.credit(), rate, scale));
        }
        List<PostingService.Line> out = new ArrayList<>(lines);
        if (net.signum() == 0) return out;
        FxRates.RevaluationAccounts gl = fxRates.revaluationAccounts(tenantId);
        String account = net.signum() > 0 ? gl.gain() : gl.loss();
        glAccountDirectory.ensureDefaultAccount(tenantId, account, actorId);
        out.add(new PostingService.Line(account, branchId, net.signum() < 0 ? net.negate() : null, net.signum() > 0 ? net : null, null, null,
                "FX conversion spread", base, null, null));
        return out;
    }

    private static BigDecimal value(BigDecimal amount, BigDecimal rate, int scale) {
        return amount == null ? BigDecimal.ZERO : amount.multiply(rate).setScale(scale, RoundingMode.HALF_UP);
    }
}
