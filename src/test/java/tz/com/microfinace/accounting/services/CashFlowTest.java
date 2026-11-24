package tz.com.microfinace.accounting.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.dto.FinancialStatement;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CashFlowTest {
    private final AccountingFixture f = new AccountingFixture();

    @Test
    void theCashFlowExplainsTheChangeInCashAsOperatingInvestingAndFinancing() {
        YearMonth month = YearMonth.from(LocalDate.now()).minusMonths(1);
        LocalDate before = month.atDay(1).minusDays(3), during = month.atDay(10);
        f.post(before, "1130", "3100", "1000000", f.headOffice);   // capital paid in before the period
        f.post(during, "1210", "1130", "600000", f.headOffice);    // loans paid out
        f.post(during, "1130", "4100", "50000", f.headOffice);     // interest received
        f.post(during, "1110", "2110", "200000", f.headOffice);    // savings deposited in cash
        f.post(during, "1410", "1130", "100000", f.headOffice);    // furniture bought
        f.post(during, "1130", "2800", "300000", f.headOffice);    // money borrowed
        f.post(during, "5200", "1290", "20000", f.headOffice);     // provision (no cash)

        FinancialStatement cf = f.reports.cashFlow(month.atDay(1), month.atEndOfMonth(), null, null, f.maker);
        Map<String, java.math.BigDecimal> t = cf.getTotals();
        // profit 30,000 (50,000 - 20,000 provision added back through the allowance), loans -600,000, deposits +200,000
        assertThat(cf.getSections().get(0).getRows().get(0).getAmount()).isEqualByComparingTo("30000");
        assertThat(t.get("netCashFromOperating")).isEqualByComparingTo("-350000");
        assertThat(t.get("netCashFromInvesting")).isEqualByComparingTo("-100000");
        assertThat(t.get("netCashFromFinancing")).isEqualByComparingTo("300000");
        assertThat(t.get("openingCash")).isEqualByComparingTo("1000000");
        assertThat(t.get("closingCash")).isEqualByComparingTo("850000");
        assertThat(t.get("difference")).isZero();
    }
}
