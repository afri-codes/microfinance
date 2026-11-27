package tz.com.microfinace.payments.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Money sent to a customer's mobile-money wallet through payment-service (BP-22 disbursement, BP-14 withdrawal,
 * BP-35 outbound). REQUESTED until payment-service accepts it (retried with backoff), SENT until the provider's final
 * answer, then SUCCESS or FAILED. A payout that could not be sent, or that failed after the money was booked out
 * (a disbursement), waits in DEAD_LETTER for a person: send again, or record that it was paid another way.
 */
@Entity
@Table(name = "mobile_payouts", uniqueConstraints = @UniqueConstraint(name = "uk_mobile_payout_reference", columnNames = "reference"),
        indexes = {@Index(name = "ix_mobile_payout_status", columnList = "status, next_attempt_at"),
                @Index(name = "ix_mobile_payout_target", columnList = "tenant_id, kind, target_id")})
@Getter
@Setter
@NoArgsConstructor
public class MobilePayout extends BaseEntity<UUID> {
    public enum Kind { LOAN_DISBURSEMENT, SAVINGS_WITHDRAWAL, COLLECTION_REFUND }

    public enum Status { REQUESTED, SENT, SUCCESS, FAILED, DEAD_LETTER, SETTLED_MANUALLY, CANCELLED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Kind kind;
    /** The loan (disbursement) or the savings transaction (withdrawal) the payout pays. */
    @Column(name = "target_id", nullable = false)
    private UUID targetId;
    @Column(name = "target_no", length = 40)
    private String targetNo;
    /** Our business reference at payment-service: a new one for each send after a failure, so a retry is a new payout. */
    @Column(nullable = false, length = 60)
    private String reference;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "phone_enc", nullable = false, length = 300)
    private String phone;
    @Column(name = "recipient_name", length = 200)
    private String recipientName;
    @Column(name = "branch_id")
    private UUID branchId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.REQUESTED;
    @Column(nullable = false)
    private int attempts;
    @Column(name = "next_attempt_at")
    private LocalDateTime nextAttemptAt;
    @Column(name = "last_error", length = 500)
    private String lastError;
    @Column(name = "provider_reference", length = 100)
    private String providerReference;
    @Column(name = "completed_at")
    private LocalDateTime completedAt;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decision_note", length = 300)
    private String decisionNote;
    /** When settled another way: the account the money actually left from (bank, cash) and that payment's reference. */
    @Column(name = "manual_account_code", length = 20)
    private String manualAccountCode;
}
