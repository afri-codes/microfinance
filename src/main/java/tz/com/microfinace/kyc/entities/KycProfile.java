package tz.com.microfinace.kyc.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The KYC of one customer (BP-08). One profile per customer, re-reviewed over the customer's life (BP-09). */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "kyc_profiles", uniqueConstraints = @UniqueConstraint(name = "uq_kyc_profiles_tenant_customer", columnNames = {"tenant_id", "customer_id"}),
        indexes = {@Index(name = "idx_kyc_profiles_tenant_status", columnList = "tenant_id, status"),
                @Index(name = "idx_kyc_profiles_review", columnList = "status, next_review_date")})
public class KycProfile extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private KycStatus status;
    @Enumerated(EnumType.STRING)
    private KycTier tier;
    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level")
    private RiskLevel riskLevel;
    /** Politically exposed person, from a confirmed PEP list match. */
    @Column(nullable = false)
    private boolean pep;
    /** Enhanced due diligence: where the customer's money comes from (ENHANCED tier). */
    @Column(name = "source_of_funds", length = 1000)
    private String sourceOfFunds;
    @Column(name = "submitted_by")
    private UUID submittedBy;
    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;
    /** First approval; for HIGH risk a second, different approver (EDD) completes it. */
    @Column(name = "first_approved_by")
    private UUID firstApprovedBy;
    @Column(name = "first_approved_at")
    private LocalDateTime firstApprovedAt;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @Column(name = "decision_reason", length = 500)
    private String decisionReason;
    @Column(name = "next_review_date")
    private LocalDate nextReviewDate;

    @OneToMany(mappedBy = "profile", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("createdAt")
    private List<KycDocument> documents = new ArrayList<>();
    @OneToMany(mappedBy = "profile", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("createdAt")
    private List<KycCheck> checks = new ArrayList<>();

    public boolean isEditable() {
        return status == KycStatus.NOT_STARTED || status == KycStatus.RETURNED || status == KycStatus.REVIEW_DUE
                || status == KycStatus.EXPIRED || status == KycStatus.REJECTED;
    }
}
