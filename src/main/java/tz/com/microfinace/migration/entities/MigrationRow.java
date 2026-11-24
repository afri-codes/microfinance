package tz.com.microfinace.migration.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tz.com.microfinace.audit.entities.NotAudited;

import java.util.UUID;

/**
 * One staged line of an uploaded file, kept as uploaded (column → value) with the outcome of the last load. Not audited
 * row by row: the upload, check, sign-off and cut-over are audited on the batch, and the records created at cut-over
 * are audited themselves.
 */
@NotAudited
@Entity
@Table(name = "migration_rows", indexes = @Index(name = "ix_migration_rows_batch", columnList = "batch_id, kind, row_no"))
@Getter
@Setter
@NoArgsConstructor
public class MigrationRow {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(name = "batch_id", nullable = false)
    private UUID batchId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MigrationKind kind;
    /** Line in the file, the header being line 1. */
    @Column(name = "row_no", nullable = false)
    private int rowNo;
    @Column(name = "legacy_ref", length = 100)
    private String legacyRef;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private String data;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RowStatus status = RowStatus.PENDING;
    @Column(length = 1000)
    private String error;
    /** The record created at cut-over (customer, account or loan) and its number. */
    @Column(name = "record_id")
    private UUID recordId;
    @Column(name = "record_no", length = 40)
    private String recordNo;

    public MigrationRow(UUID batchId, MigrationKind kind, int rowNo, String legacyRef, String data) {
        this.batchId = batchId;
        this.kind = kind;
        this.rowNo = rowNo;
        this.legacyRef = legacyRef;
        this.data = data;
    }
}
