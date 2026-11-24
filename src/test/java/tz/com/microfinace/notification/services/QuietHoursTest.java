package tz.com.microfinace.notification.services;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

class QuietHoursTest {
    private static final LocalTime FROM = LocalTime.of(20, 0), TO = LocalTime.of(7, 0);

    @Test
    void anOvernightWindowHoldsMessagesUntilTheMorning() {
        LocalDateTime evening = LocalDateTime.of(2026, 11, 23, 21, 30), night = LocalDateTime.of(2026, 11, 24, 3, 0), noon = LocalDateTime.of(2026, 11, 23, 12, 0);
        assertThat(QuietHours.endIfQuiet(FROM, TO, evening)).isEqualTo(LocalDateTime.of(2026, 11, 24, 7, 0));
        assertThat(QuietHours.endIfQuiet(FROM, TO, night)).isEqualTo(LocalDateTime.of(2026, 11, 24, 7, 0));
        assertThat(QuietHours.endIfQuiet(FROM, TO, noon)).isNull();
        assertThat(QuietHours.endIfQuiet(FROM, TO, LocalDateTime.of(2026, 11, 24, 7, 0))).as("the window ends at 07:00").isNull();
        assertThat(QuietHours.endIfQuiet(null, null, evening)).isNull();
    }

    @Test
    void aDaytimeWindowWorksToo() {
        assertThat(QuietHours.endIfQuiet(LocalTime.of(12, 0), LocalTime.of(14, 0), LocalDateTime.of(2026, 11, 23, 13, 0))).isEqualTo(LocalDateTime.of(2026, 11, 23, 14, 0));
        assertThat(QuietHours.endIfQuiet(LocalTime.of(12, 0), LocalTime.of(14, 0), LocalDateTime.of(2026, 11, 23, 15, 0))).isNull();
    }
}
