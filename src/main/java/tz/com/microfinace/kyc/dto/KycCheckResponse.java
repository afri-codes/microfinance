package tz.com.microfinace.kyc.dto;

import tz.com.microfinace.kyc.entities.CheckResult;
import tz.com.microfinace.kyc.entities.CheckType;
import tz.com.microfinace.kyc.entities.KycCheck;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class KycCheckResponse {
    private CheckType checkType;
    private String provider;
    private CheckResult result;
    private BigDecimal score;
    private String note;
    private LocalDateTime checkedAt;
    private UUID checkedBy;

    public static KycCheckResponse from(KycCheck c) {
        return new KycCheckResponse(c.getCheckType(), c.getProvider(), c.getResult(), c.getScore(), c.getNote(), c.getCheckedAt(), c.getCreatedBy());
    }
}
