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

/** A teller's day on a till: it starts empty, takes float from the vault and returns everything at closing. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "till_sessions", indexes = {@Index(name = "idx_till_sessions_till", columnList = "till_id, status"),
        @Index(name = "idx_till_sessions_teller", columnList = "tenant_id, teller_user_id, status")})
public class TillSession extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "till_id", nullable = false)
    private UUID tillId;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Column(name = "teller_user_id", nullable = false)
    private UUID tellerUserId;
    @Column(name = "business_date", nullable = false)
    private LocalDate businessDate;
    @Column(nullable = false, length = 3)
    private String currency;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SessionStatus status;
    @Column(name = "cash_in", nullable = false, precision = 19, scale = 2)
    private BigDecimal cashIn = BigDecimal.ZERO;
    @Column(name = "cash_out", nullable = false, precision = 19, scale = 2)
    private BigDecimal cashOut = BigDecimal.ZERO;
    @Column(name = "counted_balance", precision = 19, scale = 2)
    private BigDecimal countedBalance;
    /** Counted minus expected; negative is a shortage. */
    @Column(precision = 19, scale = 2)
    private BigDecimal variance;
    @Column(name = "count_id")
    private UUID countId;
    @Column(name = "counted_at")
    private LocalDateTime countedAt;
    @Column(name = "closed_by")
    private UUID closedBy;
    @Column(name = "closed_at")
    private LocalDateTime closedAt;
    @Column(name = "close_comment", length = 500)
    private String closeComment;
    @Version
    private Long version;

    /** Cash the till should hold now. */
    public BigDecimal expectedBalance() {
        return cashIn.subtract(cashOut);
    }
}
