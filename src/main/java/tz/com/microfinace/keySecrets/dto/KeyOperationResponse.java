package tz.com.microfinace.keySecrets.dto;

import tz.com.microfinace.keySecrets.entities.KeyOperation;

import java.time.LocalDateTime;
import java.util.UUID;

public record KeyOperationResponse(UUID id, String scope, KeyOperation.Action action, KeyOperation.Status status, String reason, UUID requestedBy,
                                   LocalDateTime requestedAt, UUID decidedBy, LocalDateTime decidedAt, String decisionComment, String outcome) {
    public static KeyOperationResponse of(KeyOperation o, String outcome) {
        return new KeyOperationResponse(o.getId(), o.getScopeKey(), o.getAction(), o.getStatus(), o.getReason(), o.getCreatedBy(), o.getCreatedAt(),
                o.getDecidedBy(), o.getDecidedAt(), o.getDecisionComment(), outcome);
    }
}
