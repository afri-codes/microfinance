package tz.com.microfinace.customer.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A customer moving to another branch with their accounts (BP-11): requested by one person, approved by another; the
 * customer's balance-sheet balances in the ledger move with them in one journal (income stays where it was earned).
 */
@Entity
@Table(name = "customer_branch_transfers", uniqueConstraints = @UniqueConstraint(name = "uk_branch_transfer_no", columnNames = {"tenant_id", "transfer_no"}),
        indexes = @Index(name = "ix_branch_transfers_customer", columnList = "tenant_id, customer_id"))
@Getter
@Setter
@NoArgsConstructor
public class BranchTransfer extends BaseEntity<UUID> {
    public enum Status { REQUESTED, COMPLETED, REJECTED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "transfer_no", nullable = false, length = 30)
    private String transferNo;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "from_branch_id", nullable = false)
    private UUID fromBranchId;
    @Column(name = "to_branch_id", nullable = false)
    private UUID toBranchId;
    @Column(name = "new_officer_id")
    private UUID newOfficerId;
    @Column(nullable = false, length = 500)
    private String reason;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.REQUESTED;
    @Column(name = "requested_by", nullable = false)
    private UUID requestedBy;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "decision_comment", length = 500)
    private String decisionComment;
    /** What moved: "2 savings, 1 loan, 1 credit line; 4 ledger balances". */
    @Column(length = 500)
    private String moved;
    /** Journal entry ids, one per currency, comma-separated. */
    @Column(name = "journal_entry_ids", length = 500)
    private String journalEntryIds;
}
