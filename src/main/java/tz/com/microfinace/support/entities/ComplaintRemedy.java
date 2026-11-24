package tz.com.microfinace.support.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A refund or adjustment from a complaint (BP-43 step 5): proposed by one person and applied on another's approval:
 * a refund into the customer's savings account (Dr customer refunds and compensation) or a waiver of a disputed
 * instalment's unpaid penalties.
 */
@Entity
@Table(name = "complaint_remedies", indexes = @Index(name = "ix_complaint_remedies", columnList = "complaint_id"))
@Getter
@Setter
@NoArgsConstructor
public class ComplaintRemedy extends BaseEntity<UUID> {
    public enum Type { REFUND, PENALTY_WAIVER }

    public enum Status { PROPOSED, APPLIED, REJECTED }

    @Column(name = "complaint_id", nullable = false)
    private UUID complaintId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Type type;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    /** The savings account refunded, or the instalment whose penalties are waived. */
    @Column(name = "target_id", nullable = false)
    private UUID targetId;
    @Column(nullable = false, length = 500)
    private String reason;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PROPOSED;
    @Column(name = "proposed_by", nullable = false)
    private UUID proposedBy;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "transaction_id")
    private UUID transactionId;
}
