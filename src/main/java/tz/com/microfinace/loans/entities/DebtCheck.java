package tz.com.microfinace.loans.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * The debt-burden check of an application at submission or approval (BP-64 steps 1-2): the figures, where the other
 * debts came from and whether it stopped. Counted in the client protection indicators (BP-66).
 */
@Entity
@Table(name = "debt_checks", indexes = @Index(name = "ix_debt_checks_tenant", columnList = "tenant_id, created_at"))
@Getter
@Setter
@NoArgsConstructor
public class DebtCheck extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "application_id", nullable = false)
    private UUID applicationId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    /** SUBMIT or APPROVE. */
    @Column(nullable = false, length = 20)
    private String stage;
    @Column(name = "monthly_income", precision = 19, scale = 2)
    private BigDecimal monthlyIncome;
    @Column(name = "own_monthly", nullable = false, precision = 19, scale = 2)
    private BigDecimal ownMonthly;
    @Column(name = "other_monthly", nullable = false, precision = 19, scale = 2)
    private BigDecimal otherMonthly;
    @Column(name = "new_monthly", nullable = false, precision = 19, scale = 2)
    private BigDecimal newMonthly;
    @Column(name = "debt_service_percent", precision = 9, scale = 2)
    private BigDecimal debtServicePercent;
    private Integer lenders;
    /** BUREAU or DECLARED. */
    @Column(name = "other_debt_source", nullable = false, length = 20)
    private String otherDebtSource;
    @Column(name = "enquiry_id")
    private UUID enquiryId;
    @Column(nullable = false)
    private boolean stopped;
    @Column(length = 1000)
    private String reasons;
}
