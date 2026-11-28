package tz.com.microfinace.groups.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** Group rules of an institution (BP-10 rules, BP-32): size, training, fines, loan eligibility, what a meeting collects. */
@Getter
@Setter
@Entity
@Table(name = "group_settings", uniqueConstraints = @UniqueConstraint(name = "uq_group_settings_tenant", columnNames = "tenant_id"))
public class GroupSettings extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "min_members", nullable = false)
    private int minMembers = 5;
    @Column(name = "max_members", nullable = false)
    private int maxMembers = 30;
    /** A person belongs to one borrowing group (solidarity or village bank) at a time. */
    @Column(name = "one_borrowing_group", nullable = false)
    private boolean oneBorrowingGroup = true;
    /** Pre-loan training sessions every member must attend before recognition (BP-10 step 4). */
    @Column(name = "training_sessions", nullable = false)
    private int trainingSessions = 1;
    @Column(name = "absence_fine", precision = 19, scale = 2, nullable = false)
    private BigDecimal absenceFine = BigDecimal.ZERO;
    @Column(name = "late_fine", precision = 19, scale = 2, nullable = false)
    private BigDecimal lateFine = BigDecimal.ZERO;
    /** Savings each member brings to every meeting (BP-12, compulsory savings). */
    @Column(name = "savings_per_meeting", precision = 19, scale = 2, nullable = false)
    private BigDecimal savingsPerMeeting = BigDecimal.ZERO;
    /** The savings product members' meeting savings go to; else their first open account. */
    @Column(name = "savings_product_id")
    private UUID savingsProductId;
    @Column(name = "group_fund_per_meeting", precision = 19, scale = 2, nullable = false)
    private BigDecimal groupFundPerMeeting = BigDecimal.ZERO;
    @Column(name = "social_fund_per_meeting", precision = 19, scale = 2, nullable = false)
    private BigDecimal socialFundPerMeeting = BigDecimal.ZERO;
    /** A member's shortfall is covered from the group fund before it becomes arrears (BP-32 waterfall). */
    @Column(name = "cover_from_group_fund", nullable = false)
    private boolean coverFromGroupFund = true;
    /** Group loans (BP-32 step 3): attendance over the last meetings. */
    @Column(name = "min_attendance_percent", nullable = false)
    private int minAttendancePercent = 80;
    @Column(name = "attendance_meetings", nullable = false)
    private int attendanceMeetings = 8;
    /** Next cycle: how much more a member may borrow after a clean cycle. */
    @Column(name = "next_cycle_increase_percent", nullable = false)
    private int nextCycleIncreasePercent = 25;
    /**
     * BP-10 rule: how many members of one group may be close relatives of a new member (spouse, parent, child, sibling,
     * found through the members' next-of-kin phone numbers); no limit until the institution sets one.
     */
    @Column(name = "max_close_relatives")
    private Integer maxCloseRelatives;
}
