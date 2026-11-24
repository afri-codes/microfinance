package tz.com.microfinace.kyc.dto;

import tz.com.microfinace.kyc.entities.ListCategory;
import tz.com.microfinace.kyc.entities.ScreeningResult;
import tz.com.microfinace.kyc.entities.ScreeningStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ScreeningResultResponse {
    private UUID id;
    private UUID customerId;
    private String listName;
    private String listVersion;
    private ListCategory category;
    private String matchedName;
    private BigDecimal matchScore;
    private ScreeningStatus status;
    private UUID reviewedBy;
    private LocalDateTime reviewedAt;
    private String reviewNote;
    private LocalDateTime raisedAt;

    public static ScreeningResultResponse from(ScreeningResult r) {
        return new ScreeningResultResponse(r.getId(), r.getCustomerId(), r.getListName(), r.getListVersion(), r.getCategory(),
                r.getMatchedName(), r.getMatchScore(), r.getStatus(), r.getReviewedBy(), r.getReviewedAt(), r.getReviewNote(), r.getCreatedAt());
    }
}
