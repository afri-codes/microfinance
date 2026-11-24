package tz.com.microfinace.cash.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** A teller's cash drawer, fed from its branch's vault. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "tills", uniqueConstraints = @UniqueConstraint(name = "uq_tills_code", columnNames = {"tenant_id", "code"}),
        indexes = @Index(name = "idx_tills_teller", columnList = "tenant_id, teller_user_id"))
public class Till extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Column(name = "vault_id", nullable = false)
    private UUID vaultId;
    @Column(nullable = false, length = 30)
    private String code;
    @Column(nullable = false, length = 150)
    private String name;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "teller_user_id", nullable = false)
    private UUID tellerUserId;
    /** Most cash the till may hold; above it the teller returns the excess before taking more cash in. */
    @Column(name = "till_limit", precision = 19, scale = 2)
    private BigDecimal tillLimit;
    /** Largest single cash payout the teller makes alone; above it a withdrawal needs approval. */
    @Column(name = "transaction_limit", precision = 19, scale = 2)
    private BigDecimal transactionLimit;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TillStatus status;
}
