package tz.com.microfinace.integration.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One credit bureau enquiry (BP-64 step 1): what the bureau reported about the customer's credit with other lenders,
 * kept as evidence of the debt-burden check. Accounts are stored as JSON (lender, status, balance, instalment, arrears).
 */
@Entity
@Table(name = "bureau_enquiries", indexes = @Index(name = "ix_bureau_enquiries_customer", columnList = "tenant_id, customer_id, created_at"))
@Getter
@Setter
@NoArgsConstructor
public class BureauEnquiry extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "application_id")
    private UUID applicationId;
    @Column(nullable = false, length = 60)
    private String provider;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private EnquiryStatus status;
    /** The bureau's enquiry reference. */
    @Column(length = 100)
    private String reference;
    @Column(columnDefinition = "text")
    private String accounts;
    /** Open accounts with other lenders (our own reported accounts left out). */
    @Column(name = "other_lenders", nullable = false)
    private int otherLenders;
    /** Monthly instalments of those accounts. */
    @Column(name = "other_monthly", nullable = false, precision = 19, scale = 2)
    private BigDecimal otherMonthly = BigDecimal.ZERO;
    @Column(name = "worst_dpd", nullable = false)
    private int worstDpd;
    @Column(length = 500)
    private String error;
}
