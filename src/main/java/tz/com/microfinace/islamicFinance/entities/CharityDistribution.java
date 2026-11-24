package tz.com.microfinace.islamicFinance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A payment out of the charity fund (BP-67 step 8): late charges collected on Islamic financing are never income; they
 * are given to charity, proposed by one person and approved and paid by another (the Sharia compliance officer).
 */
@Entity
@Table(name = "charity_distributions", indexes = @Index(name = "ix_charity_distributions", columnList = "tenant_id, created_at"))
@Getter
@Setter
@NoArgsConstructor
public class CharityDistribution extends BaseEntity<UUID> {
    public enum Status { PROPOSED, PAID, REJECTED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "distribution_no", nullable = false, length = 30)
    private String distributionNo;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 200)
    private String beneficiary;
    @Column(nullable = false, length = 500)
    private String purpose;
    @Column(name = "branch_id")
    private UUID branchId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PROPOSED;
    @Column(name = "proposed_by", nullable = false)
    private UUID proposedBy;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "decision_comment", length = 500)
    private String decisionComment;
    @Column(name = "bank_reference", length = 100)
    private String bankReference;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
}
