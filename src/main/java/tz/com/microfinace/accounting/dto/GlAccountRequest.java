package tz.com.microfinace.accounting.dto;

import jakarta.validation.constraints.*;
import tz.com.microfinace.accounting.entities.AccountType;

import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class GlAccountRequest {
    @NotBlank
    @Size(max = 40)
    @Pattern(regexp = "[A-Za-z0-9.-]+", message = "Letters, digits, . and -")
    private String code;
    @NotBlank
    @Size(max = 150)
    private String name;
    @NotNull
    private AccountType type;
    /** A header account of the same type; empty for a top-level account. */
    private UUID parentId;
    /** True for a grouping account that takes no postings. */
    private Boolean header;
    /** Empty = the institution's base currency. */
    @Pattern(regexp = "[A-Z]{3}", message = "Use an ISO 4217 code, e.g. TZS")
    private String currency;
    @Size(max = 500)
    private String description;
}
