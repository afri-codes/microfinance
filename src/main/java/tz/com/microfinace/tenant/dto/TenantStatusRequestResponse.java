package tz.com.microfinace.tenant.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tz.com.microfinace.tenant.entities.RequestStatus;
import tz.com.microfinace.tenant.entities.StatusAction;
import tz.com.microfinace.tenant.entities.TenantStatusRequest;

import java.time.LocalDateTime;
import java.util.UUID;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class TenantStatusRequestResponse {
    private UUID id;
    private UUID tenantId;
    private String tenantCode;
    private StatusAction action;
    private String reason;
    private RequestStatus status;
    private UUID requestedBy;
    private LocalDateTime requestedAt;
    private UUID decidedBy;
    private LocalDateTime decidedAt;

    public static TenantStatusRequestResponse from(TenantStatusRequest r) {
        return new TenantStatusRequestResponse(r.getId(), r.getTenant().getId(), r.getTenant().getCode(), r.getAction(),
                r.getReason(), r.getStatus(), r.getCreatedBy(), r.getCreatedAt(), r.getDecidedBy(), r.getDecidedAt());
    }
}
