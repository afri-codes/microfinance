package tz.com.microfinace.fxReference.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * The day's mid rate of a currency pair (1 currency = rate quoteCurrency), published for use or waiting for treasury
 * approval. A later rate for the same day and pair supersedes it.
 */
@Entity
@Table(name = "fx_rates", indexes = @Index(name = "ix_fx_rates_pair", columnList = "currency, quote_currency, rate_date, status"))
@Getter
@Setter
@NoArgsConstructor
public class FxRate extends BaseEntity<UUID> {
    @Column(name = "rate_date", nullable = false)
    private LocalDate rateDate;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "quote_currency", nullable = false, length = 3)
    private String quoteCurrency;
    @Column(nullable = false, precision = 19, scale = 8)
    private BigDecimal rate;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RateStatus status;
    /** How it was set, and why it needs approval if it does (sources differ, single source, large move, manual). */
    @Column(length = 500)
    private String basis;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    /** Who submitted the quote that produced it (the maker for maker-checker). */
    @Column(name = "submitted_by")
    private UUID submittedBy;
}
