package tz.com.microfinace.common.events;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * An event an asynchronous handler failed to process (BP-46 "event replay: replay failed events from dead-letter queues
 * after fixes"): which handler, the event itself, and why. Kept until replayed successfully or discarded with a reason.
 */
@Entity
@Table(name = "failed_events", indexes = @Index(name = "ix_failed_event_status", columnList = "status, created_at"))
@Getter
@Setter
@NoArgsConstructor
@tz.com.microfinace.audit.entities.NotAudited
public class FailedEvent extends BaseEntity<UUID> {
    public enum Status { FAILED, REPLAYED, DISCARDED }

    /** bean name and method of the handler */
    @Column(nullable = false, length = 200)
    private String handler;
    @Column(name = "event_type", nullable = false, length = 300)
    private String eventType;
    @Column(nullable = false, columnDefinition = "text")
    private String payload;
    @Column(length = 2000)
    private String error;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.FAILED;
    @Column(nullable = false)
    private int attempts = 1;
    @Column(name = "last_attempt_at")
    private LocalDateTime lastAttemptAt;
    @Column(name = "resolved_by")
    private UUID resolvedBy;
    @Column(name = "resolution_note", length = 500)
    private String resolutionNote;
}
