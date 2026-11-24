package tz.com.microfinace.consolidation.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * The group's month-end close (BP-56): every entity closed in its three books, inter-company matched and resolved,
 * eliminations approved, translated and consolidated, then approved by the CFO.
 */
@Entity
@Table(name = "cons_group_closes", uniqueConstraints = @UniqueConstraint(name = "uq_cons_group_closes", columnNames = {"group_id", "period"}))
@Getter
@Setter
@NoArgsConstructor
public class GroupClose extends BaseEntity<UUID> {
    public enum Status { PREPARED, MATCHED, ELIMINATIONS_APPROVED, CONSOLIDATED, CLOSED }

    @Column(name = "group_id", nullable = false)
    private UUID groupId;
    @Column(nullable = false, length = 7)
    private String period;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Status status = Status.PREPARED;
    @Column(name = "prepared_by", nullable = false)
    private UUID preparedBy;
    /** Per entity: base currency, period status, the three books' totals and results. */
    @Column(name = "entities", columnDefinition = "text")
    private String entities;
    /** Per currency: closing and average rate to the group currency, and each entity's equity rate. */
    @Column(columnDefinition = "text")
    private String rates;
    @Column(name = "eliminations_proposed_by")
    private UUID eliminationsProposedBy;
    @Column(name = "eliminations_approved_by")
    private UUID eliminationsApprovedBy;
    @Column(name = "consolidated_by")
    private UUID consolidatedBy;
    @Column(name = "consolidated_at")
    private LocalDateTime consolidatedAt;
    /** The consolidated balance sheet and income statement with each entity's translated column. */
    @Column(columnDefinition = "text")
    private String statements;
    @Column(name = "closed_by")
    private UUID closedBy;
    @Column(name = "closed_at")
    private LocalDateTime closedAt;
}
