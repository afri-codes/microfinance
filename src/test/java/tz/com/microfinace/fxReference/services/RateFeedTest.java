package tz.com.microfinace.fxReference.services;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.fxReference.entities.FxRate;
import tz.com.microfinace.fxReference.entities.RateSource;
import tz.com.microfinace.fxReference.entities.RateStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

class RateFeedTest {
    private final FxService fxService = mock(FxService.class);
    private final LocalDate today = LocalDate.of(2026, 11, 14);

    @Test
    void eachFeedRateIsSubmittedAsThatSourcesQuoteForTheDay() {
        FxRate published = new FxRate();
        published.setStatus(RateStatus.PUBLISHED);
        published.setRate(new BigDecimal("2605"));
        when(fxService.submit(any(), any())).thenReturn(published);
        RateFeed feed = new RateFeed(fxService, "CENTRAL_BANK=http://bot.example/rates", "TZS");

        List<RateFeed.Result> out = feed.submit(RateSource.CENTRAL_BANK, JsonMapper.builder().build()
                .readTree("{\"date\":\"2026-11-14\",\"base\":\"USD\",\"rates\":{\"TZS\":2605.1,\"KES\":129.2}}"), today);

        assertThat(out).singleElement().satisfies(r -> {
            assertThat(r.pair()).isEqualTo("USD/TZS");
            assertThat(r.outcome()).startsWith("PUBLISHED");
        });
        verify(fxService).submit(argThat(q -> q.source() == RateSource.CENTRAL_BANK && q.currency().equals("USD") && q.quoteCurrency().equals("TZS")
                && q.rate().compareTo(new BigDecimal("2605.1")) == 0 && q.date().equals(today)), any());
        assertThat(feed.submit(RateSource.CENTRAL_BANK, JsonMapper.builder().build()
                .readTree("{\"date\":\"2026-11-13\",\"base\":\"USD\",\"rates\":{\"TZS\":2600}}"), today))
                .singleElement().satisfies(r -> assertThat(r.outcome()).contains("skipped"));
        assertThatThrownBy(() -> new RateFeed(fxService, "MANUAL=http://x", "")).hasMessageContaining("MANUAL");
    }
}
