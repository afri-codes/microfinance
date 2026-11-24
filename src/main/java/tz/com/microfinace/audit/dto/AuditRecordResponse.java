package tz.com.microfinace.audit.dto;

import tz.com.microfinace.audit.entities.AuditRecord;

import java.time.LocalDateTime;
import java.util.UUID;

public record AuditRecordResponse(Long id, UUID tenantId, LocalDateTime occurredAt, UUID actorId, String actorType, String action,
                                  String operation, String entityType, String entityId, String oldValue, String newValue, String ip,
                                  String device, String correlationId, Long chainIndex, String hash) {

    public static AuditRecordResponse of(AuditRecord r) {
        return new AuditRecordResponse(r.getId(), r.getTenantId(), r.getOccurredAt(), r.getActorId(), r.getActorType(), r.getAction(),
                r.getOperation(), r.getEntityType(), r.getEntityId(), r.getOldValue(), r.getNewValue(), r.getIp(), r.getDevice(),
                r.getCorrelationId(), r.getChainIndex(), r.getHash());
    }
}
