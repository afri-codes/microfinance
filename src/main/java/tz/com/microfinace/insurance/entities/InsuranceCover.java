package tz.com.microfinace.insurance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/**
 * Cover attached to a loan product (BP-45): the insurer, the kind of cover, and the product fee (type INSURANCE)
 * that carries its premium. Every loan of the product gets a policy when it is paid out.
 */
@Entity
@Table(name = "insurance_covers", uniqueConstraints = @UniqueConstraint(name = "uk_insurance_cover_product", columnNames = {"tenant_id", "product_id", "cover_type"}))
@Getter
@Setter
@NoArgsConstructor
public class InsuranceCover extends BaseEntity<UUID> {
    public enum CoverType { CREDIT_LIFE, LOAN_PROTECTION, ASSET, HEALTH }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "product_id", nullable = false)
    private UUID productId;
    @Column(name = "insurer_id", nullable = false)
    private UUID insurerId;
    @Enumerated(EnumType.STRING)
    @Column(name = "cover_type", nullable = false, length = 20)
    private CoverType coverType;
    @Column(name = "fee_code", nullable = false, length = 30)
    private String feeCode;
    /** Cover length; empty: until the loan's maturity (credit life, loan protection). */
    @Column(name = "term_months")
    private Integer termMonths;
    @Column(nullable = false)
    private boolean active = true;
}
