package tz.com.microfinace.ecl.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/**
 * An institution's IFRS 9 setup (BR-33): staging thresholds and the accounts the allowance posts to in the IFRS book.
 * While enabled, the regulatory provision (BP-37) posts to the regulatory book only, so each book has one allowance.
 */
@Entity
@Table(name = "ecl_settings", uniqueConstraints = @UniqueConstraint(name = "uq_ecl_settings_tenant", columnNames = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class EclSettings extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false)
    private boolean enabled;
    /** Stage 2 above this many days past due (significant increase in credit risk). */
    @Column(name = "stage2_dpd", nullable = false)
    private int stage2Dpd = 30;
    /** Stage 3 above this many days past due (credit-impaired). */
    @Column(name = "stage3_dpd", nullable = false)
    private int stage3Dpd = 90;
    /** Loan-loss allowance (contra-asset), IFRS book. */
    @Column(name = "allowance_account", nullable = false, length = 40)
    private String allowanceAccount = "1290";
    @Column(name = "expense_account", nullable = false, length = 40)
    private String expenseAccount = "5200";
}
