package tz.com.microfinace.keySecrets.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** A key change waiting for a second person (dual control, BP-52): rotate a tenant's keys, or destroy them at exit. */
@Entity
@Table(name = "key_operations")
@Getter
@Setter
@NoArgsConstructor
public class KeyOperation extends BaseEntity<UUID> {
    public enum Action { ROTATE, DESTROY }

    public enum Status { PENDING, APPROVED, REJECTED }

    @Column(name = "scope_key", nullable = false, length = 40)
    private String scopeKey;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Action action;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;
    @Column(nullable = false, length = 500)
    private String reason;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "decision_comment", length = 500)
    private String decisionComment;
}
