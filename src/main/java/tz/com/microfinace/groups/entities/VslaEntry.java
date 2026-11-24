package tz.com.microfinace.groups.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One line of a VSLA member's ledger (BP-71). The money is the group's, in its own box: these are records, not
 * institution postings. Cash amounts are positive into the box, negative out of it.
 */
@Getter
@Setter
@Entity
@Table(name = "vsla_entries", indexes = @Index(name = "ix_vsla_entries_cycle", columnList = "cycle_id, customer_id"))
public class VslaEntry extends BaseEntity<UUID> {
    public enum Kind { SHARES, SOCIAL_FUND, SOCIAL_PAYOUT, FINE, LOAN_OUT, LOAN_REPAID, SERVICE_CHARGE, SHARE_OUT }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "cycle_id", nullable = false)
    private UUID cycleId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "meeting_id")
    private UUID meetingId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Kind kind;
    @Column(nullable = false)
    private int shares;
    /** Cash into (+) or out of (−) the group's box. */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(length = 300)
    private String narration;
}
