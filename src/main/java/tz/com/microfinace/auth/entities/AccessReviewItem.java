package tz.com.microfinace.auth.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** One user's access in a recertification (BP-41), as it stood when the review started, and the reviewer's decision. */
@Entity
@Table(name = "access_review_items", indexes = @Index(name = "ix_access_review_items_review", columnList = "review_id"))
@Getter
@Setter
@NoArgsConstructor
public class AccessReviewItem extends BaseEntity<UUID> {
    public enum Decision { PENDING, KEEP, REDUCE, LOCK, LOCKED_UNREVIEWED }

    @Column(name = "review_id", nullable = false)
    private UUID reviewId;
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Column(name = "user_name", length = 200)
    private String userName;
    @Column(length = 150)
    private String email;
    @Column(name = "branch_id")
    private UUID branchId;
    /** Role names, comma-separated. */
    @Column(length = 2000)
    private String roles;
    @Column(name = "last_login")
    private LocalDateTime lastLogin;
    @Column(nullable = false)
    private Boolean dormant;
    @Column(nullable = false)
    private Boolean locked;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Decision decision = Decision.PENDING;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(length = 500)
    private String comment;
    /** For REDUCE: the role change request opened (maker-checker like any role change). */
    @Column(name = "access_change_id")
    private UUID accessChangeId;
}
