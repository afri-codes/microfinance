package tz.com.microfinace.cash.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** A branch's vault in one currency. Its balance changes only with a confirmed movement and its journal. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "vaults", uniqueConstraints = {@UniqueConstraint(name = "uq_vaults_branch_currency", columnNames = {"tenant_id", "branch_id", "currency"}),
        @UniqueConstraint(name = "uq_vaults_code", columnNames = {"tenant_id", "code"})})
public class Vault extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Column(nullable = false, length = 30)
    private String code;
    @Column(nullable = false, length = 150)
    private String name;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance = BigDecimal.ZERO;
    /** Cash above this should go to the bank (insurance cover); empty = no limit. */
    @Column(name = "insurance_limit", precision = 19, scale = 2)
    private BigDecimal insuranceLimit;
    @Column(nullable = false)
    private boolean active = true;
    @Version
    private Long version;
}
