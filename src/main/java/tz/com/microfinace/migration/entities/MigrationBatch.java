package tz.com.microfinace.migration.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** One migration of an institution's legacy books (FR-TEN-14): its files, reconciliation, sign-off and cut-over. */
@Entity
@Table(name = "migration_batches", indexes = @Index(name = "ix_migration_batches_tenant", columnList = "tenant_id, status"))
@Getter
@Setter
@NoArgsConstructor
public class MigrationBatch extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false, length = 150)
    private String name;
    /** The business date the legacy balances are as of; opening journals are dated this day. */
    @Column(name = "cut_over_date", nullable = false)
    private LocalDate cutOverDate;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MigrationStatus status;
    @Column(name = "checked_by")
    private UUID checkedBy;
    @Column(name = "checked_at")
    private LocalDateTime checkedAt;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @Column(name = "approval_comment", length = 500)
    private String approvalComment;
    @Column(name = "completed_by")
    private UUID completedBy;
    @Column(name = "completed_at")
    private LocalDateTime completedAt;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
    /** The reconciliation of the last trial load or of the cut-over (JSON of MigrationReport). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String report;
    @Column(name = "last_error", length = 2000)
    private String lastError;
    @Version
    private Long version;
}
