package tz.com.microfinace.legalRecovery.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Legal action on a loan (BP-29): recommended by recovery once soft recovery failed past the thresholds, approved by
 * legal, handled internally or by an advocate or auction house; the asset repossessed, valued and sold; the proceeds
 * applied to the costs and the loan, any surplus refunded and any shortfall pursued.
 */
@Entity
@Table(name = "legal_cases", uniqueConstraints = @UniqueConstraint(name = "uk_legal_case_no", columnNames = {"tenant_id", "case_no"}),
        indexes = @Index(name = "ix_legal_cases_loan", columnList = "tenant_id, loan_id"))
@Getter
@Setter
@NoArgsConstructor
public class LegalCase extends BaseEntity<UUID> {
    public enum Status { RECOMMENDED, APPROVED, REJECTED, IN_PROGRESS, SALE_PENDING, SOLD, CLOSED }

    public enum Assignee { INTERNAL_LEGAL, ADVOCATE, AUCTION_HOUSE }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "case_no", nullable = false, length = 30)
    private String caseNo;
    @Column(name = "loan_id", nullable = false)
    private UUID loanId;
    @Column(name = "loan_no", nullable = false, length = 40)
    private String loanNo;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "dpd_at_recommendation", nullable = false)
    private int dpdAtRecommendation;
    @Column(name = "outstanding_at_recommendation", nullable = false, precision = 19, scale = 2)
    private BigDecimal outstandingAtRecommendation;
    @Column(nullable = false, length = 1000)
    private String reason;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.RECOMMENDED;
    @Column(name = "recommended_by", nullable = false)
    private UUID recommendedBy;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "decision_comment", length = 500)
    private String decisionComment;
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private Assignee assignee;
    @Column(name = "assignee_name", length = 200)
    private String assigneeName;
    /** The asset: what was repossessed, its inventory, the photos and the witnesses' signatures. */
    @Column(name = "asset_description", length = 500)
    private String assetDescription;
    @Column(name = "repossessed_on")
    private LocalDate repossessedOn;
    @Column(name = "valuation", precision = 19, scale = 2)
    private BigDecimal valuation;
    @Column(name = "sale_proceeds", precision = 19, scale = 2)
    private BigDecimal saleProceeds;
    @Column(length = 200)
    private String buyer;
    @Column(name = "sold_on")
    private LocalDate soldOn;
    @Column(name = "sale_reference", length = 100)
    private String saleReference;
    @Column(name = "sale_recorded_by")
    private UUID saleRecordedBy;
    @Column(name = "costs_recovered", precision = 19, scale = 2)
    private BigDecimal costsRecovered;
    @Column(name = "applied_to_loan", precision = 19, scale = 2)
    private BigDecimal appliedToLoan;
    @Column(name = "surplus_refunded", precision = 19, scale = 2)
    private BigDecimal surplusRefunded;
    @Column(name = "shortfall", precision = 19, scale = 2)
    private BigDecimal shortfall;
    @Column(name = "shortfall_action", length = 300)
    private String shortfallAction;
}
