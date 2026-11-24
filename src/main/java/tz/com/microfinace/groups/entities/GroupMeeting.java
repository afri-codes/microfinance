package tz.com.microfinace.groups.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A group meeting (BP-32): attendance and what each member paid, the minutes confirmed by the chairperson, and the
 * collection handed over and posted by a second person. Training sessions (BP-10 step 4) are meetings too.
 */
@Getter
@Setter
@Entity
@Table(name = "group_meetings", uniqueConstraints = @UniqueConstraint(name = "uq_group_meeting", columnNames = {"group_id", "meeting_date", "kind"}))
public class GroupMeeting extends BaseEntity<UUID> {
    public enum Kind { REGULAR, TRAINING }

    public enum Status { OPEN, SUBMITTED, CONFIRMED, POSTED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "group_id", nullable = false)
    private UUID groupId;
    @Column(name = "meeting_no", nullable = false, length = 30)
    private String meetingNo;
    @Column(name = "meeting_date", nullable = false)
    private LocalDate meetingDate;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Kind kind;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.OPEN;
    @Column(length = 4000)
    private String minutes;
    @Column(name = "minutes_file_id")
    private UUID minutesFileId;
    @Column(precision = 10, scale = 7)
    private BigDecimal latitude;
    @Column(precision = 10, scale = 7)
    private BigDecimal longitude;
    @Column(name = "present_count")
    private int presentCount;
    @Column(name = "member_count")
    private int memberCount;
    /** Cash the officer brings back: everything paid in less what was paid out at the meeting. */
    @Column(name = "handover_total", precision = 19, scale = 2)
    private BigDecimal handoverTotal = BigDecimal.ZERO;
    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;
    @Column(name = "confirm_code_hash", length = 64)
    private String confirmCodeHash;
    @Column(name = "confirm_code_sent_at")
    private LocalDateTime confirmCodeSentAt;
    @Column(name = "confirmed_with", length = 20)
    private String confirmedWith;
    @Column(name = "confirmed_at")
    private LocalDateTime confirmedAt;
    @Column(name = "posted_by")
    private UUID postedBy;
    @Column(name = "posted_at")
    private LocalDateTime postedAt;
    @Column(name = "handover_channel", length = 20)
    private String handoverChannel;
    @Column(name = "handover_reference", length = 100)
    private String handoverReference;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "group_meeting_lines", joinColumns = @JoinColumn(name = "meeting_id"))
    @OrderColumn(name = "position")
    private List<MeetingLine> lines = new ArrayList<>();
    @Version
    private Long version;
}
