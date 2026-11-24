package tz.com.microfinace.audit.services;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Inserts audit rows with plain JDBC on the caller's connection, so a record commits or rolls back with the change
 * it describes. Plain JDBC because rows are written from inside Hibernate's flush, where the session cannot persist.
 */
@Component
@RequiredArgsConstructor
public class AuditWriter {
    private final JdbcTemplate jdbcTemplate;
    private final AuditContext auditContext;

    public record Entry(UUID tenantId, String action, String entityType, String entityId, String oldValue, String newValue) {
    }

    public void write(Entry entry) {
        AuditContext.Caller c = auditContext.current();
        write(entry, c);
    }

    public void write(Entry e, AuditContext.Caller c) {
        UUID tenantId = e.tenantId() != null ? e.tenantId() : c.tenantId();
        jdbcTemplate.update("insert into audit_records (tenant_id, occurred_at, actor_id, actor_type, action, operation, entity_type, entity_id,"
                        + " old_value, new_value, ip, device, correlation_id, sealed) values (?, ?, ?, ?, ?, ?, ?, ?, cast(? as jsonb), cast(? as jsonb), ?, ?, ?, false)",
                tenantId, Timestamp.valueOf(LocalDateTime.now().truncatedTo(ChronoUnit.MICROS)), c.actorId(), c.actorType(), e.action(),
                c.operation(), e.entityType(), e.entityId(), e.oldValue(), e.newValue(), c.ip(), c.device(), c.correlationId());
    }
}
