package tz.com.microfinace.kyc.dto;

import jakarta.validation.constraints.*;
import tz.com.microfinace.kyc.entities.ListCategory;

import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class WatchlistEntryRequest {
    @NotBlank
    @Pattern(regexp = "[A-Z0-9_]{2,60}", message = "Use upper case letters, digits and _, e.g. INTERNAL_BLACKLIST")
    private String listName;
    @NotBlank
    @Size(max = 40)
    private String listVersion;
    @NotNull
    private ListCategory category;
    @NotBlank
    @Size(max = 300)
    private String fullName;
    @Size(max = 60)
    private String idNumber;
    @Past
    private LocalDate dateOfBirth;
    @Pattern(regexp = "[A-Z]{2}")
    private String countryCode;
    @Size(max = 500)
    private String remarks;
}
