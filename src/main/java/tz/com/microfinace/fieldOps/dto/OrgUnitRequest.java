package tz.com.microfinace.fieldOps.dto;

import jakarta.validation.constraints.*;
import tz.com.microfinace.fieldOps.entities.OrgUnitType;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Create a unit. Code, type and parent cannot change later except by moving the unit. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class OrgUnitRequest {
    /** Required for every unit except the head office. */
    private UUID parentId;
    @NotNull
    private OrgUnitType type;
    @NotBlank
    @Size(max = 30)
    @Pattern(regexp = "[A-Za-z0-9_-]+", message = "Letters, digits, - and _")
    private String code;
    @NotBlank
    @Size(max = 150)
    private String name;
    @Pattern(regexp = "[A-Z]{3}", message = "Use an ISO 4217 code, e.g. TZS")
    private String currency;
    @Size(max = 30)
    @Pattern(regexp = "[A-Za-z0-9_-]*", message = "Letters, digits, - and _")
    private String glSegment;
    @Size(max = 300)
    private String addressLine;
    @Size(max = 100)
    private String city;
    @Size(max = 100)
    private String region;
    @Pattern(regexp = "[A-Z]{2}", message = "Use an ISO 3166 country code, e.g. TZ")
    private String countryCode;
    @DecimalMin("-90") @DecimalMax("90")
    private BigDecimal latitude;
    @DecimalMin("-180") @DecimalMax("180")
    private BigDecimal longitude;
    @Size(max = 30)
    private String phone;
    @Email
    private String email;
    private LocalDate openingDate;
    /** Days the unit is open; empty means not set. */
    private Set<DayOfWeek> workingDays;
}
