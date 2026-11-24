package tz.com.microfinace.loans.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A bulk moratorium (BP-24, disaster or seasonal event): which loans, how long, why; proposed by one person, approved
 * and applied by another. Regulator-declared relief is not counted or classified as a restructure.
 */
@Getter
@Setter
@Entity
@Table(name = "moratorium_batches", uniqueConstraints = @UniqueConstraint(name = "uq_moratorium_batch_no", columnNames = {"tenant_id", "batch_no"}))
public class MoratoriumBatch extends BaseEntity<UUID> {
    public enum Status { PROPOSED, APPLIED, REJECTED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "batch_no", nullable = false, length = 30)
    private String batchNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PROPOSED;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private RestructureType type;
    @Column(nullable = false)
    private int periods;
    @Column(nullable = false, length = 500)
    private String reason;
    @Column(name = "evidence_file_id")
    private UUID evidenceFileId;
    /** Declared by the regulator (circular reference in the reason): not counted, the risk class is not held. */
    @Column(name = "regulatory_relief", nullable = false)
    private boolean regulatoryRelief;
    /** Comma-separated branch ids; empty means every branch. */
    @Column(name = "branch_ids", length = 2000)
    private String branchIds;
    @Column(name = "product_id")
    private UUID productId;
    /** Only loans no more than this many days late on the day of the event. */
    @Column(name = "max_dpd", nullable = false)
    private int maxDpd;
    @Column(name = "loans_applied")
    private int loansApplied;
    @Column(name = "loans_skipped")
    private int loansSkipped;
    /** Loans left out at application and why (JSON). */
    @Column(columnDefinition = "text")
    private String skipped;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "decision_comment", length = 500)
    private String decisionComment;
}
