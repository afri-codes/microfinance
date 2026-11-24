package tz.com.microfinace.fieldOps.dto;

import tz.com.microfinace.fieldOps.entities.StaffTransfer;

import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class StaffTransferResponse {
    private UUID fromOrgUnitId;
    private UUID toOrgUnitId;
    private String reason;
    private UUID portfolioSuccessorId;
    private int customersReassigned;
    private UUID transferredBy;
    private LocalDateTime transferredAt;

    public static StaffTransferResponse from(StaffTransfer t) {
        return new StaffTransferResponse(t.getFromOrgUnitId(), t.getToOrgUnitId(), t.getReason(), t.getPortfolioSuccessorId(),
                t.getCustomersReassigned(), t.getCreatedBy(), t.getCreatedAt());
    }
}
