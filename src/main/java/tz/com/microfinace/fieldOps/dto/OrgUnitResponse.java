package tz.com.microfinace.fieldOps.dto;

import tz.com.microfinace.fieldOps.entities.OrgUnit;
import tz.com.microfinace.fieldOps.entities.OrgUnitStatus;
import tz.com.microfinace.fieldOps.entities.OrgUnitType;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class OrgUnitResponse {
    private UUID id;
    private UUID parentId;
    private OrgUnitType type;
    private String code;
    private String name;
    private String glSegment;
    private OrgUnitStatus status;
    private String addressLine;
    private String city;
    private String region;
    private String countryCode;
    private BigDecimal latitude;
    private BigDecimal longitude;
    private String phone;
    private String email;
    private LocalDate openingDate;
    private List<DayOfWeek> workingDays;
    private BigDecimal cashLimit;
    private String currency;
    /** A requested cash limit waiting for approval, if any. */
    private BigDecimal pendingCashLimit;
    private String cashLimitReason;
    private UUID cashLimitRequestedBy;
    private LocalDateTime closedAt;
    private String closeReason;
    /** Child units; filled only in the tree view. */
    private List<OrgUnitResponse> children;

    public static OrgUnitResponse from(OrgUnit u) {
        return new OrgUnitResponse(u.getId(), u.getParentId(), u.getType(), u.getCode(), u.getName(), u.getGlSegment(), u.getStatus(),
                u.getAddressLine(), u.getCity(), u.getRegion(), u.getCountryCode(), u.getLatitude(), u.getLongitude(), u.getPhone(),
                u.getEmail(), u.getOpeningDate(), u.getWorkingDays().stream().sorted().toList(), u.getCashLimit(), u.getCurrency(),
                u.getPendingCashLimit(), u.getCashLimitReason(), u.getCashLimitRequestedBy(), u.getClosedAt(), u.getCloseReason(), null);
    }
}
