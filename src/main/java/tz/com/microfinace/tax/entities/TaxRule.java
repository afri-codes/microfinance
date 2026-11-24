package tz.com.microfinace.tax.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.product.entities.FeeType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A tax rule of the institution (BP-57): a tax type on a base (fees, savings interest), for every product or one, every
 * fee type or one, at a rate or exempt, in force between two dates, with the law it rests on. Drafted by one person,
 * approved by another; the most specific active rule of each tax type applies.
 */
@Entity
@Table(name = "tax_rules", indexes = @Index(name = "ix_tax_rules_tenant", columnList = "tenant_id, status"))
@Getter
@Setter
@NoArgsConstructor
public class TaxRule extends BaseEntity<UUID> {
    public enum TaxType { VAT, EXCISE, WITHHOLDING, STAMP_DUTY }

    public enum Base { FEE, SAVINGS_INTEREST }

    public enum Status { DRAFT, ACTIVE, REJECTED, RETIRED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Enumerated(EnumType.STRING)
    @Column(name = "tax_type", nullable = false, length = 20)
    private TaxType taxType;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Base base;
    @Column(name = "product_id")
    private UUID productId;
    @Enumerated(EnumType.STRING)
    @Column(name = "fee_type", length = 30)
    private FeeType feeType;
    /** Percent; 0 with exempt = true for an exemption that overrides a broader rule. */
    @Column(nullable = false, precision = 9, scale = 4)
    private BigDecimal rate;
    @Column(nullable = false)
    private boolean exempt;
    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;
    @Column(name = "effective_to")
    private LocalDate effectiveTo;
    @Column(name = "legal_reference", nullable = false, length = 300)
    private String legalReference;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.DRAFT;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @Column(name = "decision_reason", length = 500)
    private String decisionReason;

    public boolean inForce(LocalDate on) {
        return status == Status.ACTIVE && !effectiveFrom.isAfter(on) && (effectiveTo == null || !effectiveTo.isBefore(on));
    }

    /** 3 = product and fee type, 2 = product, 1 = fee type, 0 = everything. */
    public int specificity() {
        return (productId != null ? 2 : 0) + (feeType != null ? 1 : 0);
    }
}
