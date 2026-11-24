package tz.com.microfinace.riskScoring.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A customer's request for a person to review an automated decision (BP-63, BP-49), and its outcome: the decline
 * confirmed, or overridden (the application goes back for normal review).
 */
@Entity
@Table(name = "scoring_reviews", indexes = @Index(name = "ix_scoring_reviews", columnList = "tenant_id, status"))
@Getter
@Setter
@NoArgsConstructor
public class HumanReview extends BaseEntity<UUID> {
    public enum Status { OPEN, CONFIRMED, OVERRIDDEN }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "assessment_id", nullable = false)
    private UUID assessmentId;
    @Column(name = "application_id", nullable = false)
    private UUID applicationId;
    /** How the customer asked: BRANCH, CALL_CENTRE, MOBILE_APP, USSD, LETTER. */
    @Column(nullable = false, length = 20)
    private String channel;
    @Column(name = "customer_statement", length = 1000)
    private String customerStatement;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.OPEN;
    @Column(name = "reviewed_by")
    private UUID reviewedBy;
    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;
    @Column(name = "outcome_reason", length = 1000)
    private String outcomeReason;
}
