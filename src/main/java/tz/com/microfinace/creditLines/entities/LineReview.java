package tz.com.microfinace.creditLines.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** A limit review (BP-68): what the behaviour suggested, what was decided and by whom. */
@Entity
@Table(name = "credit_line_reviews", indexes = @Index(name = "ix_credit_line_reviews", columnList = "line_id"))
@Getter
@Setter
@NoArgsConstructor
public class LineReview extends BaseEntity<UUID> {
    public enum Decision { INCREASE, DECREASE, KEEP, FREEZE, CLOSE }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "line_id", nullable = false)
    private UUID lineId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Decision recommended;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Decision decision;
    @Column(name = "old_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal oldLimit;
    @Column(name = "new_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal newLimit;
    @Column(columnDefinition = "text")
    private String behaviour;
    @Column(nullable = false, length = 1000)
    private String reason;
}
