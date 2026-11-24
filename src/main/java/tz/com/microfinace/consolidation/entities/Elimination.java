package tz.com.microfinace.consolidation.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/**
 * A consolidation-only journal in the group currency (BP-56 step 3): never posted to an entity's ledger. Proposed from
 * the matches by one person, approved by another.
 */
@Entity
@Table(name = "cons_eliminations", indexes = @Index(name = "ix_cons_eliminations", columnList = "close_id"))
@Getter
@Setter
@NoArgsConstructor
public class Elimination extends BaseEntity<UUID> {
    public enum Status { PROPOSED, APPROVED }

    @Column(name = "close_id", nullable = false)
    private UUID closeId;
    @Column(name = "match_id")
    private UUID matchId;
    @Column(nullable = false, length = 300)
    private String description;
    /** [{"tenantId":..,"accountCode":"2650","name":"..","type":"LIABILITY","debit":..,"credit":..}] */
    @Column(nullable = false, columnDefinition = "text")
    private String lines;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PROPOSED;
}
