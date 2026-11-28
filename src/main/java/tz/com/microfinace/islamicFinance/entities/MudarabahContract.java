package tz.com.microfinace.islamicFinance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A Mudarabah (BP-67, profit and loss sharing): the institution provides capital (rabb al-mal), the customer runs the
 * business (mudarib). Actual profit is shared at the agreed ratio; a loss falls on the capital, unless it came from the
 * customer's negligence or breach. No fixed return is promised and nothing accrues.
 */
@Entity
@Table(name = "mudarabah_contracts", uniqueConstraints = @UniqueConstraint(name = "uk_mudarabah_no", columnNames = {"tenant_id", "contract_no"}))
@Getter
@Setter
@NoArgsConstructor
public class MudarabahContract extends BaseEntity<UUID> {
    public enum Status { PROPOSED, ACTIVE, CLOSED, REJECTED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "contract_no", nullable = false, length = 30)
    private String contractNo;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "branch_id")
    private UUID branchId;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(nullable = false, length = 500)
    private String venture;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal capital;
    /** What of the capital is still at work (capital less losses borne and capital returned). */
    @Column(name = "capital_outstanding", nullable = false, precision = 19, scale = 2)
    private BigDecimal capitalOutstanding = BigDecimal.ZERO;
    /** The institution's share of profit, in percent; the customer keeps the rest. */
    @Column(name = "institution_share_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal institutionSharePercent;
    @Column(name = "starts_on", nullable = false)
    private LocalDate startsOn;
    @Column(name = "ends_on", nullable = false)
    private LocalDate endsOn;
    @Column(name = "sharia_approval_ref", nullable = false, length = 100)
    private String shariaApprovalRef;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PROPOSED;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "closed_on")
    private LocalDate closedOn;
}
