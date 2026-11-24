package tz.com.microfinace.accounting.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.entities.JournalLine;
import tz.com.microfinace.fxReference.services.FxRates;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MultiCurrencyLedgerTest {
    private final AccountingFixture f = new AccountingFixture();
    private final LocalDate today = LocalDate.now();
    private LedgerBalancesImpl balances;
    private FxRevaluation revaluation;

    @BeforeEach
    void setUp() {
        f.chart.ensureDefaultChart(f.tenantId, f.maker.userId());
        f.fxToBase.put("USD", new BigDecimal("2600"));
        balances = new LedgerBalancesImpl(f.accountRepository, f.lineRepository);
        when(f.fxRates.revaluationAccounts(any())).thenReturn(new FxRates.RevaluationAccounts("4600", "5600"));
        revaluation = new FxRevaluation(f.lineRepository, f.accountRepository, mock(GlAccountDirectory.class), f.posting, f.ledger, f.fxRates);
    }

    @Test
    void aUsdJournalCarriesBaseAmountsAndBalancesInBothCurrencies() {
        post("USD-1", "USD", List.of(PostingService.Line.debit("1130", f.branch, new BigDecimal("100.00")),
                PostingService.Line.credit("2110", f.branch, new BigDecimal("100.00"))));

        JournalLine bank = f.lines.get(0);
        assertThat(bank.getCurrency()).isEqualTo("USD");
        assertThat(bank.getBaseDebit()).isEqualByComparingTo("260000");
        assertThat(bank.getFxRate()).isEqualByComparingTo("2600");
        assertThat(balances.balanceIn(f.tenantId, "1130", null, "USD")).isEqualByComparingTo("100");
        assertThat(balances.balance(f.tenantId, "1130", null)).as("reports are in base").isEqualByComparingTo("260000");
        assertThat(balances.balanced(f.tenantId)).isTrue();
    }

    @Test
    void aMixedCurrencyJournalBalancesInBaseAndRoundingIsAbsorbed() {
        // a USD transfer credited to a TZS account, the spread kept as FX income
        post("MIX-1", "TZS", List.of(
                new PostingService.Line("1130", f.branch, new BigDecimal("100.00"), null, null, null, null, "USD", null, null),
                PostingService.Line.credit("2110", f.branch, new BigDecimal("257400")),
                PostingService.Line.credit("4600", f.branch, new BigDecimal("2600"))));
        assertThat(balances.balanced(f.tenantId)).isTrue();

        assertThatThrownBy(() -> post("MIX-2", "TZS", List.of(
                new PostingService.Line("1130", f.branch, new BigDecimal("100.00"), null, null, null, null, "USD", null, null),
                PostingService.Line.credit("2110", f.branch, new BigDecimal("250000")))))
                .hasMessageContaining("does not balance in TZS");

        // 2 x 0.01 USD = 26.01 + 26.01 TZS, but 0.02 USD = 52.01 TZS: one cent of rounding goes onto the largest line
        f.fxToBase.put("USD", new BigDecimal("2600.555"));
        post("ROUND-1", "USD", List.of(PostingService.Line.debit("1130", f.branch, new BigDecimal("0.01")),
                PostingService.Line.debit("1130", f.branch, new BigDecimal("0.01")),
                PostingService.Line.credit("2110", f.branch, new BigDecimal("0.02"))));
        assertThat(balances.balanced(f.tenantId)).isTrue();
    }

    @Test
    void revaluationRestatesForeignBalancesOnceAndReversalsMirrorBothCurrencies() {
        post("USD-2", "TZS", List.of(new PostingService.Line("1130", f.branch, new BigDecimal("100.00"), null, null, null, null, "USD", null, null),
                PostingService.Line.credit("3100", f.branch, new BigDecimal("260000"))));
        f.fxToBase.put("USD", new BigDecimal("2700"));

        String done = revaluation.revalue(f.tenantId, today, f.maker.userId());

        assertThat(done).contains("gains 10000");
        assertThat(balances.balance(f.tenantId, "1130", null)).isEqualByComparingTo("270000");
        assertThat(balances.balanceIn(f.tenantId, "1130", null, "USD")).as("still 100 dollars").isEqualByComparingTo("100");
        assertThat(balances.balance(f.tenantId, "4600", null)).isEqualByComparingTo("-10000");
        assertThat(revaluation.revalue(f.tenantId, today, f.maker.userId())).as("same day again").contains("already at the day's rates");
        assertThat(balances.balance(f.tenantId, "4600", null)).isEqualByComparingTo("-10000");

        f.fxToBase.put("USD", new BigDecimal("2650"));
        assertThat(revaluation.revalue(f.tenantId, today.plusDays(1), f.maker.userId())).contains("losses 5000");
        assertThat(balances.balance(f.tenantId, "1130", null)).isEqualByComparingTo("265000");

        var original = post("USD-3", "USD", List.of(PostingService.Line.debit("1130", f.branch, new BigDecimal("10.00")),
                PostingService.Line.credit("2110", f.branch, new BigDecimal("10.00"))));
        f.fxToBase.put("USD", new BigDecimal("9999")); // the reversal must not re-convert
        f.posting.reverse(f.tenantId, original.getId(), "REV-3", today, "test", f.maker.userId());
        assertThat(balances.balanceIn(f.tenantId, "2110", null, "USD")).isEqualByComparingTo("0");
        assertThat(balances.balance(f.tenantId, "2110", null)).isEqualByComparingTo("0");
        assertThat(balances.balanced(f.tenantId)).isTrue();
    }

    private tz.com.microfinace.accounting.dto.JournalResponse post(String id, String currency, List<PostingService.Line> lines) {
        return f.posting.post(new PostingService.Posting(f.tenantId, id, "TEST", today, "test " + id, currency, lines, f.maker.userId()));
    }
}
