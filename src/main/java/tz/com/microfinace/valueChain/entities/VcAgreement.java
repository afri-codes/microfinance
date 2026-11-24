package tz.com.microfinace.valueChain.entities;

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
 * A tripartite agreement (BP-70): a farmer group or cooperative, an input supplier paid directly against delivery notes,
 * and an offtaker who deducts the loans from the farmers' sale proceeds and remits them. Its loans use a product whose
 * schedule follows the crop calendar (grace in the growing season, balloon at harvest).
 */
@Entity
@Table(name = "vc_agreements", uniqueConstraints = @UniqueConstraint(name = "uq_vc_agreements_no", columnNames = {"tenant_id", "agreement_no"}))
@Getter
@Setter
@NoArgsConstructor
public class VcAgreement extends BaseEntity<UUID> {
    public enum Status { DRAFT, ACTIVE, CLOSED, REJECTED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "agreement_no", nullable = false, length = 30)
    private String agreementNo;
    @Column(name = "group_id", nullable = false)
    private UUID groupId;
    @Column(name = "product_id", nullable = false)
    private UUID productId;
    @Column(nullable = false, length = 60)
    private String crop;
    @Column(nullable = false, length = 30)
    private String season;
    @Column(name = "planting_on", nullable = false)
    private LocalDate plantingOn;
    @Column(name = "harvest_on", nullable = false)
    private LocalDate harvestOn;
    @Column(name = "supplier_name", nullable = false, length = 150)
    private String supplierName;
    @Column(name = "supplier_account", nullable = false, length = 60)
    private String supplierAccount;
    @Column(name = "offtaker_name", nullable = false, length = 150)
    private String offtakerName;
    @Column(name = "offtaker_account", length = 60)
    private String offtakerAccount;
    @Column(name = "input_package", nullable = false, length = 500)
    private String inputPackage;
    @Column(name = "max_per_farmer", nullable = false, precision = 19, scale = 2)
    private BigDecimal maxPerFarmer;
    /** Weather-index insurance attached (BP-45): the policy reference; payouts are applied to the loans. */
    @Column(name = "insurance_policy", length = 100)
    private String insurancePolicy;
    /** The signed agreement (uploaded files), comma-separated ids. */
    @Column(name = "document_ids", length = 500)
    private String documentIds;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.DRAFT;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
}
