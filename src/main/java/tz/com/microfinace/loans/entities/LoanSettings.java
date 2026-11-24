package tz.com.microfinace.loans.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** An institution's lending settings: approval authority, affordability cap, offer validity and channel accounts. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "loan_settings", uniqueConstraints = @UniqueConstraint(name = "uq_loan_settings_tenant", columnNames = "tenant_id"))
public class LoanSettings extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** Up to this amount one approver decides; above it the branch's credit committee votes (BP-20). Empty = one approver always. */
    @Column(name = "single_approver_limit", precision = 19, scale = 2)
    private BigDecimal singleApproverLimit;
    /** Largest instalment as a percentage of net monthly income (BP-18 step 3). */
    @Column(name = "max_instalment_to_income", nullable = false, precision = 9, scale = 4)
    private BigDecimal maxInstalmentToIncomePercent;
    @Column(name = "offer_validity_days", nullable = false)
    private int offerValidityDays;
    /** Cash account used when the institution has no tills. */
    @Column(name = "cash_account_code", nullable = false, length = 40)
    private String cashAccountCode;
    @Column(name = "mobile_money_account_code", nullable = false, length = 40)
    private String mobileMoneyAccountCode;
    @Column(name = "bank_account_code", nullable = false, length = 40)
    private String bankAccountCode;
    /** Deferred fees after a payment ahead of the schedule (BP-55); empty = PROPORTIONAL. */
    @Enumerated(EnumType.STRING)
    @Column(name = "eir_prepayment", length = 20)
    private EirPrepayment eirPrepayment;

    public LoanSettings(UUID tenantId, BigDecimal singleApproverLimit, BigDecimal maxInstalmentToIncomePercent, int offerValidityDays,
                        String cashAccountCode, String mobileMoneyAccountCode, String bankAccountCode) {
        this(tenantId, singleApproverLimit, maxInstalmentToIncomePercent, offerValidityDays, cashAccountCode, mobileMoneyAccountCode,
                bankAccountCode, EirPrepayment.PROPORTIONAL);
    }
}
