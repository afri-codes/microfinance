package tz.com.microfinace.compliance.services;

import org.junit.jupiter.api.Test;
import tz.com.microfinace.compliance.entities.AmlEvent;
import tz.com.microfinace.compliance.entities.AmlOutcome;
import tz.com.microfinace.compliance.entities.AmlSettings;
import tz.com.microfinace.kyc.entities.ListCategory;
import tz.com.microfinace.kyc.entities.RiskLevel;
import tz.com.microfinace.kyc.services.CustomerRiskDirectory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AmlRulesTest {
    private final LocalDateTime now = LocalDateTime.of(2026, 11, 14, 10, 0);
    private final AmlSettings settings = new AmlSettings(); // cash threshold 10,000,000; hold from 60, block from 90
    private final CustomerRiskDirectory.CustomerRisk ordinary = new CustomerRiskDirectory.CustomerRisk(RiskLevel.LOW, false, false, false);

    @Test
    void smallTransactionsPass() {
        assertThat(run(check(false, "CASH", "50000"), List.of(), ordinary).outcome()).isEqualTo(AmlOutcome.ALLOW);
    }

    @Test
    void largeCashIsAlertedAndStructuringJustBelowTheThresholdToo() {
        AmlRules.Result large = run(check(false, "CASH", "12000000"), List.of(), ordinary);
        assertThat(large.scenarios()).containsExactly("LARGE_CASH");
        assertThat(large.outcome()).isEqualTo(AmlOutcome.ALERT);

        List<AmlEvent> history = List.of(event(false, "CASH", "9500000", 30), event(false, "CASH", "9000000", 50));
        AmlRules.Result structuring = run(check(false, "CASH", "9800000"), history, ordinary);
        assertThat(structuring.scenarios()).containsExactly("STRUCTURING");
        assertThat(structuring.score()).isEqualTo(60);
        assertThat(structuring.outcome()).as("money in is reported, never held").isEqualTo(AmlOutcome.ALERT);
    }

    @Test
    void moneyOutRightAfterMoneyInIsHeldAndWithAHighRiskCustomerBlocked() {
        List<AmlEvent> history = List.of(event(false, "BANK", "5000000", 10));
        AmlRules.Result rapid = run(check(true, "BANK", "4500000"), history, ordinary);
        assertThat(rapid.scenarios()).containsExactly("RAPID_IN_OUT");
        assertThat(rapid.outcome()).as("score 50: alert only").isEqualTo(AmlOutcome.ALERT);

        AmlRules.Result dormant = run(new TransactionMonitor.Check(UUID.randomUUID(), UUID.randomUUID(), "r", "SAVINGS_WITHDRAWAL", true, "BANK",
                new BigDecimal("4500000"), "TZS", "SA-1", null, LocalDate.of(2025, 1, 1), Set.of(), null), history, ordinary);
        assertThat(dormant.scenarios()).containsExactly("RAPID_IN_OUT", "DORMANT_REACTIVATION");
        assertThat(dormant.outcome()).isEqualTo(AmlOutcome.BLOCK); // 90

        AmlRules.Result pep = run(check(true, "BANK", "4500000"), history, new CustomerRiskDirectory.CustomerRisk(RiskLevel.HIGH, true, false, false));
        assertThat(pep.score()).isEqualTo(70);
        assertThat(pep.outcome()).isEqualTo(AmlOutcome.HOLD);
    }

    @Test
    void velocityCountsTheLastDay() {
        List<AmlEvent> history = new ArrayList<>();
        for (int i = 0; i < 10; i++) history.add(event(false, "MOBILE_MONEY", "10000", 60 + i));
        assertThat(run(check(false, "MOBILE_MONEY", "10000"), history, ordinary).scenarios()).containsExactly("VELOCITY");
    }

    @Test
    void sanctionsDecideOnTheirOwn() {
        CustomerRiskDirectory.CustomerRisk potential = new CustomerRiskDirectory.CustomerRisk(RiskLevel.LOW, false, true, false);
        CustomerRiskDirectory.CustomerRisk confirmed = new CustomerRiskDirectory.CustomerRisk(RiskLevel.LOW, false, false, true);
        assertThat(run(check(true, "BANK", "1000"), List.of(), potential).outcome()).isEqualTo(AmlOutcome.HOLD);
        assertThat(run(check(true, "BANK", "1000"), List.of(), confirmed).outcome()).isEqualTo(AmlOutcome.BLOCK);
        assertThat(run(check(false, "BANK", "1000"), List.of(), confirmed).outcome()).isEqualTo(AmlOutcome.ALERT);

        AmlRules.Result payee = AmlRules.evaluate(new AmlRules.Input(new TransactionMonitor.Check(UUID.randomUUID(), UUID.randomUUID(), "r",
                "SAVINGS_WITHDRAWAL", true, "BANK", new BigDecimal("1000"), "TZS", "SA-1", "Ivan Petrovich Sokolov", null, Set.of(), null),
                new BigDecimal("1000"), List.of(), now, settings, ordinary, false,
                List.of(new CustomerRiskDirectory.NameHit("OFAC SDN", ListCategory.SANCTION, "Ivan Petrovich Sokolov", new BigDecimal("1.0000")))));
        assertThat(payee.scenarios()).containsExactly("COUNTERPARTY_MATCH");
        assertThat(payee.outcome()).isEqualTo(AmlOutcome.HOLD);
    }

    private AmlRules.Result run(TransactionMonitor.Check c, List<AmlEvent> history, CustomerRiskDirectory.CustomerRisk risk) {
        return AmlRules.evaluate(new AmlRules.Input(c, c.amount(), history, now, settings, risk, false, List.of()));
    }

    private static TransactionMonitor.Check check(boolean outbound, String channel, String amount) {
        return new TransactionMonitor.Check(UUID.randomUUID(), UUID.randomUUID(), "r", outbound ? "SAVINGS_WITHDRAWAL" : "SAVINGS_DEPOSIT", outbound,
                channel, new BigDecimal(amount), "TZS", "SA-1", null, LocalDate.of(2026, 11, 1), Set.of(), null);
    }

    private AmlEvent event(boolean outbound, String channel, String amount, int minutesAgo) {
        AmlEvent e = new AmlEvent();
        e.setOutbound(outbound);
        e.setChannel(channel);
        e.setAmountBase(new BigDecimal(amount));
        e.setOccurredAt(now.minusMinutes(minutesAgo));
        e.setOutcome(AmlOutcome.ALLOW);
        return e;
    }
}
