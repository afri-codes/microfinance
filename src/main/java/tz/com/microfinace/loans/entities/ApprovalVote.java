package tz.com.microfinace.loans.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/** A committee member's vote on an application (BP-20 step 3). */
@Embeddable
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class ApprovalVote {
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Column(name = "approve", nullable = false)
    private boolean approve;
    @Column(name = "comment", length = 500)
    private String comment;
    @Column(name = "voted_at", nullable = false)
    private LocalDateTime votedAt;
}
