package tz.com.microfinace.fieldApp.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * The officer's end-of-day handover (BP-31 steps 7 and 8, FR-FLD-05): what the officer declares, what the teller
 * counts against the collections total, and, for a difference, the supervisor's decision.
 */
@Getter
@Setter
@Entity
@Table(name = "field_cash_handovers")
public class CashHandover extends BaseEntity<UUID> {
    public enum Status { PENDING, RECEIVED, VARIANCE_REVIEW, SHORTAGE_CHARGED, INVESTIGATION, CLOSED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "handover_no", nullable = false, length = 30)
    private String handoverNo;
    @Column(name = "officer_id", nullable = false)
    private UUID officerId;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Column(nullable = false, length = 3)
    private String currency;
    /** Cash the officer should hold: collections less earlier handovers. */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal expected;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal declared;
    @Column(name = "channel", nullable = false, length = 20)
    private String channel;
    @Column(length = 100)
    private String reference;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PENDING;
    @Column(precision = 19, scale = 2)
    private BigDecimal received;
    @Column(name = "received_by")
    private UUID receivedBy;
    @Column(name = "received_at")
    private LocalDateTime receivedAt;
    /** Received less expected: negative is a shortage. */
    @Column(precision = 19, scale = 2)
    private BigDecimal variance;
    @Column(name = "reviewed_by")
    private UUID reviewedBy;
    @Column(name = "review_comment", length = 500)
    private String reviewComment;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
}
