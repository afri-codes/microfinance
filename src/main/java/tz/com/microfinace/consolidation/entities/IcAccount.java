package tz.com.microfinace.consolidation.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/**
 * An entity's account that holds business with one other group entity (BP-56 step 2): what it is owed or owes, income
 * from or charges to it, its investment in it, or (in a subsidiary) the equity the parent's investment stands for.
 */
@Entity
@Table(name = "cons_ic_accounts", uniqueConstraints = @UniqueConstraint(name = "uq_cons_ic_accounts", columnNames = {"group_id", "tenant_id", "account_code"}))
@Getter
@Setter
@NoArgsConstructor
public class IcAccount extends BaseEntity<UUID> {
    public enum Kind { RECEIVABLE, PAYABLE, INCOME, EXPENSE, INVESTMENT, EQUITY }

    @Column(name = "group_id", nullable = false)
    private UUID groupId;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "account_code", nullable = false, length = 20)
    private String accountCode;
    @Column(name = "counterparty_tenant_id", nullable = false)
    private UUID counterpartyTenantId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Kind kind;
}
