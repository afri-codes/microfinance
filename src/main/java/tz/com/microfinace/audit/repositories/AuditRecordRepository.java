package tz.com.microfinace.audit.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.QueryHint;
import org.hibernate.jpa.HibernateHints;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;
import tz.com.microfinace.audit.entities.AuditRecord;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface AuditRecordRepository extends JpaRepository<AuditRecord, Long> {

    /** Search by tenant (null = platform), entity, actor, action and time (FR: searchable by entity, user and time). */
    @Query("select r from AuditRecord r where ((:platform = true and r.tenantId is null) or r.tenantId = :tenantId)"
            + " and (:entityType is null or r.entityType = :entityType) and (:entityId is null or r.entityId = :entityId)"
            + " and (:actorId is null or r.actorId = :actorId) and (:action is null or r.action = :action)"
            + " and (:operation is null or r.operation = :operation)"
            + " and r.occurredAt >= :from and r.occurredAt < :to order by r.id desc")
    Page<AuditRecord> search(@Param("platform") boolean platform, @Param("tenantId") UUID tenantId, @Param("entityType") String entityType,
                             @Param("entityId") String entityId, @Param("actorId") UUID actorId, @Param("action") String action,
                             @Param("operation") String operation, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to,
                             Pageable pageable);

    /** Read-only: the sealer writes the chain columns with one JDBC batch, never through the session. */
    @QueryHints(@QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true"))
    List<AuditRecord> findTop1000BySealedFalseOrderByIdAsc();

    /** One page of a chain; a query per scope so each walks ix_audit_chain instead of sorting the whole tenant on every page. */
    default List<AuditRecord> chain(boolean platform, UUID tenantId, long after, Pageable pageable) {
        return platform ? platformChain(after, pageable) : tenantChain(tenantId, after, pageable);
    }

    @Query("select r from AuditRecord r where r.tenantId is null and r.chainIndex > :after and r.sealed = true order by r.chainIndex")
    List<AuditRecord> platformChain(@Param("after") long after, Pageable pageable);

    @Query("select r from AuditRecord r where r.tenantId = :tenantId and r.chainIndex > :after and r.sealed = true order by r.chainIndex")
    List<AuditRecord> tenantChain(@Param("tenantId") UUID tenantId, @Param("after") long after, Pageable pageable);

    @Query("select count(r) from AuditRecord r where r.sealed = false and ((:platform = true and r.tenantId is null) or r.tenantId = :tenantId)")
    long countUnsealed(@Param("platform") boolean platform, @Param("tenantId") UUID tenantId);
}
