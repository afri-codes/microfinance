package tz.com.microfinace.fxReference.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fxReference.entities.*;
import tz.com.microfinace.fxReference.repositories.FxQuoteRepository;
import tz.com.microfinace.fxReference.repositories.FxRateRepository;
import tz.com.microfinace.fxReference.repositories.FxSettingsRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FxServiceTest {
    private final AuthContext treasury = new AuthContext(UUID.randomUUID(), null, null, "SUPER_ADMIN");
    private final AuthContext checker = new AuthContext(UUID.randomUUID(), null, null, "SUPER_ADMIN");
    private final LocalDate today = LocalDate.of(2026, 11, 14);
    private final List<FxQuote> quotes = new ArrayList<>();
    private final List<FxRate> rates = new ArrayList<>();
    private final FxQuoteRepository quoteRepository = mock(FxQuoteRepository.class);
    private final FxRateRepository rateRepository = mock(FxRateRepository.class);
    private final FxSettingsRepository settingsRepository = mock(FxSettingsRepository.class);
    private FxService fx;

    @BeforeEach
    void setUp() {
        fx = new FxService(quoteRepository, rateRepository, settingsRepository);
        ReflectionTestUtils.setField(fx, "tolerancePercent", BigDecimal.ONE);
        ReflectionTestUtils.setField(fx, "dayMovePercent", new BigDecimal("5"));
        ReflectionTestUtils.setField(fx, "maxAgeDays", 5);
        when(quoteRepository.save(any())).thenAnswer(inv -> {
            FxQuote q = inv.getArgument(0);
            q.setCreatedAt(LocalDateTime.now().plusNanos(quotes.size()));
            quotes.add(q);
            return q;
        });
        when(quoteRepository.findByRateDateAndCurrencyAndQuoteCurrency(any(), any(), any())).thenAnswer(inv -> quotes.stream()
                .filter(q -> q.getRateDate().equals(inv.getArgument(0)) && q.getCurrency().equals(inv.getArgument(1)) && q.getQuoteCurrency().equals(inv.getArgument(2))).toList());
        when(rateRepository.save(any())).thenAnswer(inv -> {
            FxRate r = inv.getArgument(0);
            if (r.getId() == null) {
                r.setId(UUID.randomUUID());
                r.setCreatedAt(LocalDateTime.now().plusNanos(rates.size()));
                rates.add(r);
            }
            return r;
        });
        when(rateRepository.findById(any())).thenAnswer(inv -> rates.stream().filter(r -> r.getId().equals(inv.getArgument(0))).findFirst());
        when(rateRepository.findByRateDateAndCurrencyAndQuoteCurrencyAndStatusIn(any(), any(), any(), any())).thenAnswer(inv -> rates.stream()
                .filter(r -> r.getRateDate().equals(inv.getArgument(0)) && r.getCurrency().equals(inv.getArgument(1)) && r.getQuoteCurrency().equals(inv.getArgument(2))
                        && inv.<List<RateStatus>>getArgument(3).contains(r.getStatus())).toList());
        when(rateRepository.findFirstByCurrencyAndQuoteCurrencyAndStatusAndRateDateLessThanEqualOrderByRateDateDescCreatedAtDesc(any(), any(), any(), any()))
                .thenAnswer(inv -> rates.stream().filter(r -> r.getCurrency().equals(inv.getArgument(0)) && r.getQuoteCurrency().equals(inv.getArgument(1))
                        && r.getStatus() == inv.getArgument(2) && !r.getRateDate().isAfter(inv.getArgument(3)))
                        .max(Comparator.comparing(FxRate::getRateDate).thenComparing(FxRate::getCreatedAt)));
        when(settingsRepository.findByTenantId(any())).thenReturn(Optional.empty());
    }

    @Test
    void twoAgreeingSourcesPublishAtOnceOtherwiseTreasuryApproves() {
        FxRate one = submit(today, "USD", "TZS", RateSource.CENTRAL_BANK, "2650.00");
        assertThat(one.getStatus()).isEqualTo(RateStatus.PENDING_APPROVAL);
        assertThat(one.getBasis()).contains("one source only");
        FxRate two = submit(today, "USD", "TZS", RateSource.MARKET, "2660.00");
        assertThat(two.getStatus()).isEqualTo(RateStatus.PUBLISHED);
        assertThat(two.getRate()).isEqualByComparingTo("2655");
        assertThat(one.getStatus()).isEqualTo(RateStatus.SUPERSEDED);
        assertThat(fx.mid(today, "USD", "TZS")).isEqualByComparingTo("2655");
        assertThat(fx.mid(today, "TZS", "USD").multiply(new BigDecimal("2655"))).isCloseTo(BigDecimal.ONE, org.assertj.core.data.Offset.offset(new BigDecimal("0.0000001")));

        FxRate apart = submit(today.plusDays(1), "USD", "TZS", RateSource.CENTRAL_BANK, "2650");
        FxRate apart2 = submit(today.plusDays(1), "USD", "TZS", RateSource.MARKET, "2700");
        assertThat(apart2.getStatus()).isEqualTo(RateStatus.PENDING_APPROVAL);
        assertThat(apart2.getBasis()).contains("sources differ by 1.87%");
        assertThat(fx.mid(today.plusDays(1), "USD", "TZS")).as("yesterday's until approved").isEqualByComparingTo("2655");
        assertThatThrownBy(() -> fx.decide(apart2.getId(), true, treasury)).hasMessage("You cannot approve a change you made");
        fx.decide(apart2.getId(), true, checker);
        assertThat(fx.mid(today.plusDays(1), "USD", "TZS")).isEqualByComparingTo("2675");

        FxRate manual = submit(today.plusDays(2), "USD", "TZS", RateSource.MANUAL, "2676");
        assertThat(manual.getStatus()).isEqualTo(RateStatus.PENDING_APPROVAL);
        submit(today.plusDays(3), "USD", "TZS", RateSource.CENTRAL_BANK, "2900");
        FxRate jump = submit(today.plusDays(3), "USD", "TZS", RateSource.MARKET, "2905");
        assertThat(jump.getBasis()).contains("moved 8.");
    }

    @Test
    void crossRatesStaleRatesAndCustomerConversionWithTheSpread() {
        publish(today, "USD", "TZS", "2600");
        publish(today, "USD", "KES", "130");
        assertThat(fx.mid(today, "KES", "TZS")).as("crossed through USD").isEqualByComparingTo(new BigDecimal("20.0000000000000"));
        assertThatThrownBy(() -> fx.mid(today.plusDays(6), "USD", "TZS")).hasMessageContaining("within 5 days");

        FxRates.Conversion c = fx.convert(UUID.randomUUID(), today, new BigDecimal("100"), "USD", "TZS"); // default spread 1%
        assertThat(c.rate()).isEqualByComparingTo("2574");
        assertThat(c.converted()).isEqualByComparingTo("257400.00");
        assertThat(c.spread()).isEqualByComparingTo("2600.00");
    }

    private FxRate submit(LocalDate date, String ccy, String quote, RateSource source, String rate) {
        return fx.submit(new FxService.QuoteRequest(date, ccy, quote, source, new BigDecimal(rate)), treasury);
    }

    private void publish(LocalDate date, String ccy, String quote, String rate) {
        submit(date, ccy, quote, RateSource.CENTRAL_BANK, rate);
        submit(date, ccy, quote, RateSource.MARKET, rate);
    }
}
