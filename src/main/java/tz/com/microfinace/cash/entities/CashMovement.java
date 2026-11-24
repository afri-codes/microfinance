package tz.com.microfinace.cash.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** A movement of physical cash. createdBy started it; a different user confirms vault movements (dual custody). */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "cash_movements",
        uniqueConstraints = @UniqueConstraint(name = "uq_cash_movements_no", columnNames = {"tenant_id", "movement_no"}),
        indexes = {@Index(name = "idx_cash_movements_session", columnList = "till_session_id"),
                @Index(name = "idx_cash_movements_vault", columnList = "vault_id, status"),
                @Index(name = "idx_cash_movements_reference", columnList = "tenant_id, reference")})
public class CashMovement extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "movement_no", nullable = false, length = 30)
    private String movementNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MovementType type;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Column(name = "vault_id")
    private UUID vaultId;
    @Column(name = "till_session_id")
    private UUID tillSessionId;
    /** The receiving vault of a transfer. */
    @Column(name = "to_vault_id")
    private UUID toVaultId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MovementStatus status;
    @Column(name = "business_date", nullable = false)
    private LocalDate businessDate;
    /** e.g. the savings transaction id, or the bank slip number. */
    @Column(length = 100)
    private String reference;
    @Column(length = 300)
    private String narration;
    @Column(name = "confirmed_by")
    private UUID confirmedBy;
    @Column(name = "confirmed_at")
    private LocalDateTime confirmedAt;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
    /** Second journal of a transfer, posted when the other branch receives it. */
    @Column(name = "receipt_journal_entry_id")
    private UUID receiptJournalEntryId;
}
