package tz.com.microfinace.customer.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tz.com.microfinace.customer.entities.CustomerStatus;
import tz.com.microfinace.customer.entities.CustomerStatusHistory;

import java.time.LocalDateTime;
import java.util.UUID;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class StatusHistoryResponse {
    private CustomerStatus fromStatus;
    private CustomerStatus toStatus;
    private String reason;
    private UUID changedBy;
    private LocalDateTime changedAt;

    public static StatusHistoryResponse from(CustomerStatusHistory h) {
        return new StatusHistoryResponse(h.getFromStatus(), h.getToStatus(), h.getReason(), h.getCreatedBy(), h.getCreatedAt());
    }
}
