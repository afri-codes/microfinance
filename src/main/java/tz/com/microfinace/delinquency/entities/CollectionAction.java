package tz.com.microfinace.delinquency.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** A contact or step on a case (DB collection_actions): call, visit (geo-tagged), SMS, letter, guarantor notice, offset. */
@Entity
@Table(name = "collection_actions", indexes = @Index(name = "ix_collection_actions_case", columnList = "case_id, at"))
@Getter
@Setter
@NoArgsConstructor
public class CollectionAction extends BaseEntity<UUID> {
    public enum Type { CALL, VISIT, SMS, LETTER, GUARANTOR_NOTICE, SAVINGS_OFFSET, NOTE }

    public enum Outcome { PROMISE, DISPUTE, UNREACHABLE, REFUSED, PAID, NO_ANSWER, SENT, DONE }

    @Column(name = "case_id", nullable = false)
    private UUID caseId;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Type type;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Outcome outcome;
    @Column(nullable = false)
    private LocalDateTime at;
    @Column(length = 4000)
    private String notes;
    @Column(precision = 9, scale = 6)
    private BigDecimal latitude;
    @Column(precision = 9, scale = 6)
    private BigDecimal longitude;
    @Column(name = "actor_id")
    private UUID actorId;
}
