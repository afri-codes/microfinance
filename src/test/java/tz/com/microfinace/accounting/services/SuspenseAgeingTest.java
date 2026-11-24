package tz.com.microfinace.accounting.services;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class SuspenseAgeingTest {
    private final SuspenseAgeing ageing = new SuspenseAgeing(mock(org.springframework.context.ApplicationEventPublisher.class));
    private final LocalDate today = LocalDate.of(2026, 11, 23);

    private static Object[] line(LocalDate d, String amount) {
        return new Object[]{d, new BigDecimal(amount), "receipt"};
    }

    @Test
    void theBalanceIsMadeOfTheNewestPostingsAndTheOldOnesAreOverdue() {
        // 150,000 open; newest first: 40,000 today, 60,000 five days ago, 100,000 forty days ago (of which 50,000 is still open)
        SuspenseAgeing.Position p = ageing.position("2410", "Unidentified receipts suspense", UUID.randomUUID(), "TZS", new BigDecimal("150000"),
                List.<Object[]>of(line(today, "40000"), line(today.minusDays(5), "60000"), line(today.minusDays(40), "100000")), today);
        assertThat(p.items()).hasSize(3);
        assertThat(p.items().get(2).amount()).isEqualByComparingTo("50000");
        assertThat(p.buckets().get("0-2")).isEqualByComparingTo("40000");
        assertThat(p.buckets().get("3-7")).isEqualByComparingTo("60000");
        assertThat(p.buckets().get("31+")).isEqualByComparingTo("50000");
        assertThat(p.oldestDays()).isEqualTo(40);
        assertThat(p.overdue()).isTrue();
    }

    @Test
    void freshItemsAreNotOverdue() {
        SuspenseAgeing.Position p = ageing.position("2450", "Savings offset clearing", UUID.randomUUID(), "TZS", new BigDecimal("-10000"),
                List.<Object[]>of(line(today.minusDays(1), "10000")), today);
        assertThat(p.balance()).isEqualByComparingTo("10000");
        assertThat(p.overdue()).isFalse();
        assertThat(SuspenseAgeing.bucket(31)).isEqualTo("31+");
    }
}
