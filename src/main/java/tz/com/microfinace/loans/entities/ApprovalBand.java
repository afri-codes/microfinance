package tz.com.microfinace.loans.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A row of the institution's loan approval matrix (BP-20): applications above {@code fromAmount} up to {@code toAmount}
 * are decided at {@code level} (one approver, or a branch, regional, head-office or board credit committee) within
 * {@code slaHours} of the recommendation. Insider loans always go to the board.
 */
@Entity
@Table(name = "loan_approval_bands", indexes = @Index(name = "ix_loan_approval_bands_tenant", columnList = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class ApprovalBand extends BaseEntity<UUID> {
    public static final String SINGLE = "SINGLE";

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** Exclusive lower bound; 0 for the first band. */
    @Column(name = "from_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal fromAmount;
    /** Inclusive upper bound; empty for the top band. */
    @Column(name = "to_amount", precision = 19, scale = 2)
    private BigDecimal toAmount;
    /** SINGLE, BRANCH_CREDIT, REGIONAL_CREDIT, HEAD_OFFICE_CREDIT or BOARD_CREDIT. */
    @Column(nullable = false, length = 30)
    private String level;
    @Column(name = "sla_hours", nullable = false)
    private Integer slaHours;
}
