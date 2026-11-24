package tz.com.microfinace.customer.dto;

import jakarta.validation.constraints.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tz.com.microfinace.customer.entities.AddressType;

import java.math.BigDecimal;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class AddressDto {
    @NotNull
    private AddressType type;
    @Size(max = 300)
    private String line;
    @Size(max = 100)
    private String city;
    @Size(max = 100)
    private String district;
    @Size(max = 100)
    private String region;
    @Pattern(regexp = "[A-Z]{2}", message = "Use an ISO 3166 country code, e.g. TZ")
    private String countryCode;
    @DecimalMin("-90") @DecimalMax("90")
    private BigDecimal latitude;
    @DecimalMin("-180") @DecimalMax("180")
    private BigDecimal longitude;
    /** Optional; false when omitted. */
    private Boolean primary;
}
