package tz.com.microfinace.audit.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.util.UUID;

/** A security officer's sign-off of one day's privileged activity (BP-41 daily review), with what they found. */
@Entity
@Table(name = "audit_daily_reviews", uniqueConstraints = @UniqueConstraint(name = "uk_audit_daily_review", columnNames = {"tenant_id", "review_date"}))
@Getter
@Setter
@NoArgsConstructor
@NotAudited
public class DailyAuditReview extends BaseEntity<UUID> {
    @Column(name = "tenant_id")
    private UUID tenantId;
    @Column(name = "review_date", nullable = false)
    private LocalDate reviewDate;
    @Column(name = "reviewed_by", nullable = false)
    private UUID reviewedBy;
    @Column(name = "items_reviewed", nullable = false)
    private int itemsReviewed;
    @Column(length = 2000)
    private String findings;
    @Column(name = "escalated", nullable = false)
    private boolean escalated;
}
