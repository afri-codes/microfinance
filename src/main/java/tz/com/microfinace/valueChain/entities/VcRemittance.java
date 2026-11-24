package tz.com.microfinace.valueChain.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Money remitted for the farmers' loans with a file of who it is for (BP-70): the offtaker's deductions from sale
 * proceeds, or a weather-index insurance payout. Reconciled per farmer, then applied by someone other than who imported it.
 */
@Entity
@Table(name = "vc_remittances", uniqueConstraints = @UniqueConstraint(name = "uq_vc_remittances_ref", columnNames = {"tenant_id", "reference"}))
@Getter
@Setter
@NoArgsConstructor
public class VcRemittance extends BaseEntity<UUID> {
    public enum Source { OFFTAKER, INSURANCE }

    public enum Status { MISMATCH, RECONCILED, APPLIED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "agreement_id", nullable = false)
    private UUID agreementId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Source source;
    @Column(nullable = false, length = 100)
    private String reference;
    @Column(name = "remitted_total", nullable = false, precision = 19, scale = 2)
    private BigDecimal remittedTotal;
    @Column(name = "lines_total", nullable = false, precision = 19, scale = 2)
    private BigDecimal linesTotal;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;
    @Column(name = "applied_by")
    private UUID appliedBy;
    @Column(name = "applied_at")
    private LocalDateTime appliedAt;
}
