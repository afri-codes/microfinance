package tz.com.microfinace.savings.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** An institution's savings operating settings: channel ledger accounts and approval thresholds. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "savings_settings", uniqueConstraints = @UniqueConstraint(name = "uq_savings_settings_tenant", columnNames = "tenant_id"))
public class SavingsSettings extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "cash_account_code", nullable = false, length = 40)
    private String cashAccountCode;
    @Column(name = "mobile_money_account_code", nullable = false, length = 40)
    private String mobileMoneyAccountCode;
    @Column(name = "bank_account_code", nullable = false, length = 40)
    private String bankAccountCode;
    /** Withdrawals above this need a second user's approval; empty = never. */
    @Column(name = "withdrawal_approval_limit", precision = 19, scale = 2)
    private BigDecimal withdrawalApprovalLimit;
    /** Cash deposits from this amount need the source of funds; empty = never. */
    @Column(name = "large_cash_threshold", precision = 19, scale = 2)
    private BigDecimal largeCashThreshold;
}
