package tz.com.microfinace.cash.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** Ledger accounts the cash package posts to; the defaults match the default chart of accounts. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "cash_settings", uniqueConstraints = @UniqueConstraint(name = "uq_cash_settings_tenant", columnNames = "tenant_id"))
public class CashSettings extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "vault_account_code", nullable = false, length = 40)
    private String vaultAccountCode;
    @Column(name = "till_account_code", nullable = false, length = 40)
    private String tillAccountCode;
    @Column(name = "bank_account_code", nullable = false, length = 40)
    private String bankAccountCode;
    @Column(name = "transit_account_code", nullable = false, length = 40)
    private String transitAccountCode;
    /** Teller shortages receivable. */
    @Column(name = "shortage_account_code", nullable = false, length = 40)
    private String shortageAccountCode;
    /** Cash overage suspense. */
    @Column(name = "overage_account_code", nullable = false, length = 40)
    private String overageAccountCode;
    /** Dual custody of vaults (BP-33 steps 1 and 6): vault cash moves only on a vault day opened and confirmed by two custodians. */
    @Column(name = "vault_custody")
    private Boolean vaultCustody;
}
