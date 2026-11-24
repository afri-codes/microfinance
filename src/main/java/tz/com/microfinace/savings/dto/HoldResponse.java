package tz.com.microfinace.savings.dto;

import tz.com.microfinace.savings.entities.HoldStatus;
import tz.com.microfinace.savings.entities.HoldType;
import tz.com.microfinace.savings.entities.SavingsHold;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class HoldResponse {
    private UUID id;
    private HoldType type;
    private BigDecimal amount;
    private String reason;
    private String referenceType;
    private String referenceId;
    private LocalDate expiresOn;
    private HoldStatus status;
    private UUID placedBy;
    private LocalDateTime placedAt;
    private UUID releasedBy;
    private LocalDateTime releasedAt;
    private String releaseReason;

    public static HoldResponse from(SavingsHold h) {
        return new HoldResponse(h.getId(), h.getType(), h.getAmount(), h.getReason(), h.getReferenceType(), h.getReferenceId(), h.getExpiresOn(),
                h.getStatus(), h.getCreatedBy(), h.getCreatedAt(), h.getReleasedBy(), h.getReleasedAt(), h.getReleaseReason());
    }
}
