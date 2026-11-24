package tz.com.microfinace.eod.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** Provisioning rates per class (configure to the regulator's current rules) and the accounts the provision posts to. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "eod_settings", uniqueConstraints = @UniqueConstraint(name = "uq_eod_settings_tenant", columnNames = "tenant_id"))
public class EodSettings extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "current_rate", nullable = false, precision = 9, scale = 4)
    private BigDecimal currentRate;
    @Column(name = "especially_mentioned_rate", nullable = false, precision = 9, scale = 4)
    private BigDecimal especiallyMentionedRate;
    @Column(name = "substandard_rate", nullable = false, precision = 9, scale = 4)
    private BigDecimal substandardRate;
    @Column(name = "doubtful_rate", nullable = false, precision = 9, scale = 4)
    private BigDecimal doubtfulRate;
    @Column(name = "loss_rate", nullable = false, precision = 9, scale = 4)
    private BigDecimal lossRate;
    /** Loan-loss provision expense. */
    @Column(name = "provision_expense_account", nullable = false, length = 40)
    private String provisionExpenseAccount;
    /** Loan-loss allowance (contra-asset). */
    @Column(name = "allowance_account", nullable = false, length = 40)
    private String allowanceAccount;

    public BigDecimal rate(ParClass c) {
        return switch (c) {
            case CURRENT -> currentRate;
            case ESPECIALLY_MENTIONED -> especiallyMentionedRate;
            case SUBSTANDARD -> substandardRate;
            case DOUBTFUL -> doubtfulRate;
            case LOSS -> lossRate;
        };
    }
}
