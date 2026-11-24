package tz.com.microfinace.groups.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** A solidarity group, village bank or VSLA (BP-10): where and when it meets, who runs it, and its cycle. */
@Getter
@Setter
@Entity
@Table(name = "customer_groups", uniqueConstraints = @UniqueConstraint(name = "uq_group_no", columnNames = {"tenant_id", "group_no"}))
public class CustomerGroup extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "group_no", nullable = false, length = 30)
    private String groupNo;
    @Column(nullable = false, length = 120)
    private String name;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private GroupType type;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private GroupStatus status = GroupStatus.FORMING;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    /** The village or service centre it meets in (an org unit of type CENTRE), if any. */
    @Column(name = "centre_id")
    private UUID centreId;
    @Column(name = "officer_id", nullable = false)
    private UUID officerId;
    @Column(name = "meeting_place", length = 200)
    private String meetingPlace;
    @Column(precision = 10, scale = 7)
    private BigDecimal latitude;
    @Column(precision = 10, scale = 7)
    private BigDecimal longitude;
    @Enumerated(EnumType.STRING)
    @Column(name = "meeting_day", length = 10)
    private DayOfWeek meetingDay;
    @Enumerated(EnumType.STRING)
    @Column(name = "meeting_frequency", nullable = false, length = 10)
    private MeetingFrequency meetingFrequency;
    @Column(length = 3, nullable = false)
    private String currency;
    @Column(name = "cycle_no", nullable = false)
    private int cycleNo = 1;
    @Column(name = "constitution_file_id")
    private UUID constitutionFileId;
    @Column(name = "formed_on")
    private LocalDate formedOn;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @Version
    private Long version;
}
