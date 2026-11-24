package tz.com.microfinace.groups.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A group loan application (BP-32 group loan cycle): one application of the group, with a loan application per
 * member that goes through the normal approval; members who fail the group rules are left out with the reason.
 */
@Getter
@Setter
@Entity
@Table(name = "group_loan_applications")
public class GroupLoanApplication extends BaseEntity<UUID> {
    public enum Status { DRAFTED, SUBMITTED, DISBURSED, CANCELLED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "group_id", nullable = false)
    private UUID groupId;
    @Column(name = "reference", nullable = false, length = 30)
    private String reference;
    @Column(name = "cycle_no", nullable = false)
    private int cycleNo;
    @Column(name = "product_id", nullable = false)
    private UUID productId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.DRAFTED;
    /** The meeting where the group endorsed its members' requests (BP-32 step 2). */
    @Column(name = "endorsement_meeting_id")
    private UUID endorsementMeetingId;
    @Column(name = "endorsement_file_id")
    private UUID endorsementFileId;
    /** Members and their applications or exclusion reasons (JSON). */
    @Column(columnDefinition = "text", nullable = false)
    private String members;
    @Column(name = "disbursed_at")
    private LocalDateTime disbursedAt;
}
