package tz.com.microfinace.savings.entities;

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

/** A hold, lien or freeze (BP-16, FR-SAV-08). Placed by one user and released by another; createdBy is the placer. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "savings_holds", indexes = @Index(name = "idx_savings_holds_account", columnList = "account_id, status"))
public class SavingsHold extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "account_id", nullable = false)
    private UUID accountId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private HoldType type;
    /** Empty for a freeze. */
    @Column(precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 500)
    private String reason;
    /** e.g. COURT_ORDER, LOAN; with the referenced record. */
    @Column(name = "reference_type", length = 40)
    private String referenceType;
    @Column(name = "reference_id", length = 100)
    private String referenceId;
    @Column(name = "expires_on")
    private LocalDate expiresOn;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private HoldStatus status;
    @Column(name = "released_by")
    private UUID releasedBy;
    @Column(name = "released_at")
    private LocalDateTime releasedAt;
    @Column(name = "release_reason", length = 500)
    private String releaseReason;

    /** In force on that date. */
    public boolean isEffective(LocalDate on) {
        return status == HoldStatus.ACTIVE && (expiresOn == null || !on.isAfter(expiresOn));
    }
}
