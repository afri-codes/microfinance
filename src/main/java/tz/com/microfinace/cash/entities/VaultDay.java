package tz.com.microfinace.cash.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A vault's business day under dual custody (BP-33 steps 1 and 6): one custodian counts it open by denomination, a
 * second counts and confirms; the same at close, when the vault must also be under its insurance limit (or the
 * exception recorded). While custody is on, vault cash moves only on an open day.
 */
@Getter
@Setter
@Entity
@Table(name = "vault_days", uniqueConstraints = @UniqueConstraint(name = "uq_vault_day", columnNames = {"vault_id", "business_date"}))
public class VaultDay extends BaseEntity<UUID> {
    public enum Status { OPENING, OPEN, CLOSING, CLOSED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "vault_id", nullable = false)
    private UUID vaultId;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "business_date", nullable = false)
    private LocalDate businessDate;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Column(name = "open_count_id")
    private UUID openCountId;
    @Column(name = "open_counted", precision = 19, scale = 2)
    private BigDecimal openCounted;
    @Column(name = "open_variance", precision = 19, scale = 2)
    private BigDecimal openVariance;
    @Column(name = "open_confirmed_by")
    private UUID openConfirmedBy;
    @Column(name = "opened_at")
    private LocalDateTime openedAt;

    @Column(name = "closed_by")
    private UUID closedBy;
    @Column(name = "close_count_id")
    private UUID closeCountId;
    @Column(name = "close_counted", precision = 19, scale = 2)
    private BigDecimal closeCounted;
    @Column(name = "close_variance", precision = 19, scale = 2)
    private BigDecimal closeVariance;
    @Column(name = "close_confirmed_by")
    private UUID closeConfirmedBy;
    @Column(name = "closed_at")
    private LocalDateTime closedAt;
    /** Why the vault stays above its insurance limit overnight, when it does. */
    @Column(name = "insurance_exception", length = 500)
    private String insuranceException;
    @Column(length = 500)
    private String comment;
    @Version
    private Long version;
}
