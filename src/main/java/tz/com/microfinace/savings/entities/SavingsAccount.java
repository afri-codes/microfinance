package tz.com.microfinace.savings.entities;

import tz.com.microfinace.keySecrets.services.Sealing;
import tz.com.microfinace.keySecrets.services.PersonalDataHolder;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A deposit account (BP-12). The balance changes only together with a transaction row and its journal, in one
 * transaction; the version column stops two concurrent updates from both succeeding.
 */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "savings_accounts",
        uniqueConstraints = @UniqueConstraint(name = "uq_savings_accounts_no", columnNames = {"tenant_id", "account_no"}),
        indexes = {@Index(name = "idx_savings_accounts_customer", columnList = "tenant_id, customer_id"),
                @Index(name = "idx_savings_accounts_status", columnList = "tenant_id, status")})
public class SavingsAccount extends BaseEntity<UUID> implements PersonalDataHolder {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "account_no", nullable = false, length = 30)
    private String accountNo;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "product_id", nullable = false)
    private UUID productId;
    /** The version the account was opened on; it keeps these terms even after the product changes. */
    @Column(name = "product_version_id", nullable = false)
    private UUID productVersionId;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Column(nullable = false, length = 3)
    private String currency;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SavingsAccountStatus status;
    @Column(name = "ledger_balance", nullable = false, precision = 19, scale = 2)
    private BigDecimal ledgerBalance = BigDecimal.ZERO;
    /** Deposits first pay any overdue loan instalment of the holder (BP-13 step 6). */
    @Column(name = "auto_sweep")
    private Boolean autoSweep;
    /** Interest earned and not yet credited, unrounded. */
    @Column(name = "accrued_interest", nullable = false, precision = 19, scale = 6)
    private BigDecimal accruedInterest = BigDecimal.ZERO;
    /** Part of the accrued interest already accrued in the ledger (rounded). */
    @Column(name = "accrued_in_ledger", nullable = false, precision = 19, scale = 2)
    private BigDecimal accruedInLedger = BigDecimal.ZERO;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Mandate mandate;
    @Column(name = "nominee_name", length = 150)
    private String nomineeName;
    @Column(name = "nominee_phone", length = 30)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyNomineePhone;
    @Column(name = "nominee_phone_enc", length = 300)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String nomineePhoneEnc;
    @Column(name = "nominee_relationship", length = 50)
    private String nomineeRelationship;
    @Column(name = "opened_on", nullable = false)
    private LocalDate openedOn;
    @Column(name = "term_months")
    private Integer termMonths;
    @Column(name = "maturity_date")
    private LocalDate maturityDate;
    @Enumerated(EnumType.STRING)
    @Column(name = "maturity_instruction")
    private MaturityInstruction maturityInstruction;
    @Column(name = "opening_fee_charged", nullable = false)
    private boolean openingFeeCharged;
    /** Last deposit or withdrawal by the customer; dormancy counts from here. */
    @Column(name = "last_customer_activity_on")
    private LocalDate lastCustomerActivityOn;
    @Column(name = "last_accrual_date")
    private LocalDate lastAccrualDate;
    @Column(name = "last_interest_posted_on")
    private LocalDate lastInterestPostedOn;
    @Column(name = "last_maintenance_fee_month", length = 7)
    private String lastMaintenanceFeeMonth;
    @Column(name = "dormant_since")
    private LocalDate dormantSince;
    @Column(name = "reactivation_requested_by")
    private UUID reactivationRequestedBy;
    @Column(name = "reactivation_requested_at")
    private LocalDateTime reactivationRequestedAt;
    @Column(name = "reactivation_reason", length = 500)
    private String reactivationReason;
    @Column(name = "closed_on")
    private LocalDate closedOn;
    @Column(name = "closed_by")
    private UUID closedBy;
    @Column(name = "close_reason", length = 500)
    private String closeReason;
    @Version
    private Long version;

    public boolean isOpen() {
        return status != SavingsAccountStatus.CLOSED;
    }

    /** A term account before its maturity date. */
    public boolean isLocked(LocalDate on) {
        return maturityDate != null && on.isBefore(maturityDate);
    }

    // ---------------------------------------------------------------- encrypted personal data (BP-52)

    public String getNomineePhone() {
        return nomineePhoneEnc != null ? Sealing.open("savings.nomineePhone", nomineePhoneEnc) : legacyNomineePhone;
    }

    public void setNomineePhone(String value) {
        nomineePhoneEnc = Sealing.seal(tenantId, "savings.nomineePhone", value);
        legacyNomineePhone = nomineePhoneEnc == null ? value : null;
    }

    @Override
    public boolean hasPlaintextPersonalData() {
        return legacyNomineePhone != null;
    }

    @Override
    public void encryptPersonalData() {
        setNomineePhone(getNomineePhone());
    }
}
