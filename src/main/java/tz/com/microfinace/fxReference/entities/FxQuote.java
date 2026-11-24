package tz.com.microfinace.fxReference.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** One source's rate for a day: 1 {@code currency} = {@code rate} {@code quoteCurrency} (BP-53 step 1). */
@Entity
@Table(name = "fx_quotes", indexes = @Index(name = "ix_fx_quotes_pair", columnList = "rate_date, currency, quote_currency"))
@Getter
@Setter
@NoArgsConstructor
public class FxQuote extends BaseEntity<UUID> {
    @Column(name = "rate_date", nullable = false)
    private LocalDate rateDate;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "quote_currency", nullable = false, length = 3)
    private String quoteCurrency;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RateSource source;
    @Column(nullable = false, precision = 19, scale = 8)
    private BigDecimal rate;
}
