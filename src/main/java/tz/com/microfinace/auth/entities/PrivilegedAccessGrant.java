package tz.com.microfinace.auth.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Just-in-time privileged access (BP-52): a role held for a short window, with a reason and ticket, approved by another
 * person, and removed automatically when the window ends. A break-glass grant starts at once without approval, alerts
 * the security officer, and must be reviewed afterwards. Everything done during the window is in the audit trail.
 */
@Entity
@Table(name = "privileged_access_grants", indexes = @Index(name = "ix_priv_grant_status", columnList = "status, ends_at"))
@Getter
@Setter
@NoArgsConstructor
public class PrivilegedAccessGrant extends BaseEntity<UUID> {
    public enum Status { REQUESTED, ACTIVE, EXPIRED, REVOKED, REJECTED }

    @Column(name = "tenant_id")
    private UUID tenantId;
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Column(name = "role_id", nullable = false)
    private UUID roleId;
    @Column(name = "role_name", length = 100)
    private String roleName;
    @Column(nullable = false, length = 500)
    private String reason;
    @Column(length = 100)
    private String ticket;
    @Column(nullable = false)
    private int minutes;
    @Column(name = "break_glass", nullable = false)
    private boolean breakGlass;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.REQUESTED;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "starts_at")
    private LocalDateTime startsAt;
    @Column(name = "ends_at")
    private LocalDateTime endsAt;
    /** The user did not already hold the role: it is taken away again at the end. */
    @Column(name = "role_added", nullable = false)
    private boolean roleAdded;
    @Column(name = "reviewed_by")
    private UUID reviewedBy;
    @Column(name = "review_note", length = 500)
    private String reviewNote;
}
