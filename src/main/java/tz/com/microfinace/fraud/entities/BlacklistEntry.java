package tz.com.microfinace.fraud.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * The internal blacklist (BP-39): an ID number or phone of a confirmed fraudster, held as the same blind index the
 * customer records use (never the value itself); onboarding with it is refused. Removed only by another person.
 */
@Entity
@Table(name = "fraud_blacklist", indexes = @Index(name = "ix_fraud_blacklist", columnList = "tenant_id, kind, value_index, status"))
@Getter
@Setter
@NoArgsConstructor
public class BlacklistEntry extends BaseEntity<UUID> {
    public enum Kind { ID_NUMBER, PHONE }

    public enum Status { ACTIVE, REMOVED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Kind kind;
    @Column(name = "value_index", nullable = false, length = 200)
    private String valueIndex;
    /** Masked, for people (e.g. "+2557****321"). */
    @Column(nullable = false, length = 100)
    private String label;
    @Column(nullable = false, length = 500)
    private String reason;
    @Column(name = "case_id")
    private UUID caseId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;
    @Column(name = "removed_by")
    private UUID removedBy;
    @Column(name = "removed_at")
    private LocalDateTime removedAt;
    @Column(name = "removal_reason", length = 500)
    private String removalReason;
}
