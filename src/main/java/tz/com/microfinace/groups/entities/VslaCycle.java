package tz.com.microfinace.groups.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** A VSLA savings cycle (BP-71): share price, limits, the loan service charge, and the share-out at the end. */
@Getter
@Setter
@Entity
@Table(name = "vsla_cycles", uniqueConstraints = @UniqueConstraint(name = "uq_vsla_cycle", columnNames = {"group_id", "cycle_no"}))
public class VslaCycle extends BaseEntity<UUID> {
    public enum Status { ACTIVE, SHARED_OUT }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "group_id", nullable = false)
    private UUID groupId;
    @Column(name = "cycle_no", nullable = false)
    private int cycleNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;
    @Column(name = "share_price", nullable = false, precision = 19, scale = 2)
    private BigDecimal sharePrice;
    @Column(name = "min_shares", nullable = false)
    private int minShares = 1;
    @Column(name = "max_shares", nullable = false)
    private int maxShares = 5;
    @Column(name = "social_fund_per_meeting", nullable = false, precision = 19, scale = 2)
    private BigDecimal socialFundPerMeeting = BigDecimal.ZERO;
    /** Flat service charge on internal loans, per month (e.g. 10%). */
    @Column(name = "service_charge_percent", nullable = false, precision = 9, scale = 4)
    private BigDecimal serviceChargePercent;
    /** A member may borrow up to this many times the value of their shares. */
    @Column(name = "loan_multiple", nullable = false)
    private int loanMultiple = 3;
    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;
    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;
    @Column(name = "share_value", precision = 19, scale = 6)
    private BigDecimal shareValue;
    @Column(name = "shared_out_at")
    private LocalDateTime sharedOutAt;
    @Column(name = "shared_out_by")
    private UUID sharedOutBy;
    @Version
    private Long version;
}
