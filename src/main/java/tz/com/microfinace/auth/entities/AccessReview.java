package tz.com.microfinace.auth.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A periodic recertification of staff access (BP-41): every staff user's roles as they stood when it started, each
 * confirmed, reduced or locked by a reviewer other than that user; whatever is still unreviewed at the deadline is
 * locked. Closed by someone other than who started it, as audit evidence.
 */
@Entity
@Table(name = "access_reviews", uniqueConstraints = @UniqueConstraint(name = "uk_access_review_no", columnNames = {"tenant_id", "review_no"}))
@Getter
@Setter
@NoArgsConstructor
public class AccessReview extends BaseEntity<UUID> {
    public enum Status { OPEN, CLOSED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "review_no", nullable = false, length = 30)
    private String reviewNo;
    /** e.g. "2026-Q4". */
    @Column(nullable = false, length = 40)
    private String period;
    @Column(name = "due_on", nullable = false)
    private LocalDate dueOn;
    /** Users with no sign-in for this many days are marked dormant for the reviewer. */
    @Column(name = "dormant_days", nullable = false)
    private Integer dormantDays;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.OPEN;
    @Column(name = "started_by", nullable = false)
    private UUID startedBy;
    @Column(name = "closed_by")
    private UUID closedBy;
    @Column(name = "closed_at")
    private LocalDateTime closedAt;
}
