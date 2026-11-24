package tz.com.microfinace.consolidation.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One side of inter-company business against the other's, in the group currency (BP-56 step 2): A's receivable from B
 * against B's payable to A, A's income from B against B's charge, the parent's investment against the subsidiary's equity.
 */
@Entity
@Table(name = "cons_ic_matches", indexes = @Index(name = "ix_cons_ic_matches", columnList = "close_id"))
@Getter
@Setter
@NoArgsConstructor
public class IcMatch extends BaseEntity<UUID> {
    public enum Type { BALANCE, INCOME_EXPENSE, INVESTMENT_EQUITY }

    public enum Status { MATCHED, MISMATCH, ACCEPTED }

    @Column(name = "close_id", nullable = false)
    private UUID closeId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Type type;
    /** The receivable, income or investment side. */
    @Column(name = "tenant_a", nullable = false)
    private UUID tenantA;
    @Column(name = "tenant_b", nullable = false)
    private UUID tenantB;
    @Column(name = "amount_a", nullable = false, precision = 19, scale = 4)
    private BigDecimal amountA;
    @Column(name = "amount_b", nullable = false, precision = 19, scale = 4)
    private BigDecimal amountB;
    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal difference;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;
    @Column(length = 1000)
    private String resolution;
    @Column(name = "resolved_by")
    private UUID resolvedBy;
}
