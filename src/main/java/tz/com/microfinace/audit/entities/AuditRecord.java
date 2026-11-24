package tz.com.microfinace.audit.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One audited event (BP-41, DB design audit.audit_records): who did what to which record, with old and new values.
 * Append-only: rows are inserted by {@code AuditWriter} and a database trigger refuses any change except the one-time
 * sealing, which links the row into its tenant's hash chain ({@link #chainIndex}, {@link #prevHash}, {@link #hash}).
 */
@Entity
@Table(name = "audit_records", indexes = {
        @Index(name = "ix_audit_tenant_time", columnList = "tenant_id, occurred_at"),
        @Index(name = "ix_audit_entity", columnList = "tenant_id, entity_type, entity_id"),
        @Index(name = "ix_audit_actor", columnList = "tenant_id, actor_id, occurred_at"),
        @Index(name = "ix_audit_unsealed", columnList = "sealed, id"),
        @Index(name = "ix_audit_chain", columnList = "tenant_id, chain_index")
})
@Getter
@Setter
@NoArgsConstructor
public class AuditRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    /** Null for platform-level records (platform users, subscription plans). */
    @Column(name = "tenant_id")
    private UUID tenantId;
    @Column(name = "occurred_at", nullable = false)
    private LocalDateTime occurredAt;
    @Column(name = "actor_id")
    private UUID actorId;
    /** USER (signed-in staff or customer), SYSTEM (jobs, listeners) or ANONYMOUS (sign-in attempts). */
    @Column(name = "actor_type", nullable = false, length = 20)
    private String actorType;
    /** CREATE, UPDATE, DELETE, LOGIN_SUCCESS, LOGIN_FAILED, EXPORT. */
    @Column(nullable = false, length = 30)
    private String action;
    /** The business operation behind it: the endpoint's permission code (APPROVE_LOAN_DISBURSEMENT), or the job name. */
    @Column(length = 120)
    private String operation;
    @Column(name = "entity_type", nullable = false, length = 80)
    private String entityType;
    @Column(name = "entity_id", length = 80)
    private String entityId;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "old_value", columnDefinition = "jsonb")
    private String oldValue;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "new_value", columnDefinition = "jsonb")
    private String newValue;
    @Column(length = 64)
    private String ip;
    @Column(name = "device", length = 300)
    private String device;
    @Column(name = "correlation_id", length = 100)
    private String correlationId;
    @Column(nullable = false)
    private boolean sealed;
    @Column(name = "chain_index")
    private Long chainIndex;
    @Column(name = "prev_hash", length = 64)
    private String prevHash;
    @Column(length = 64)
    private String hash;
}
