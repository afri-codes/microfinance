package tz.com.microfinace.notification.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class PreferenceDto {
    /** Repayment reminders and overdue notices; receipts are always sent. */
    @NotNull
    private Boolean reminders;
    /** Overrides the customer record's language; empty = use it. */
    @Pattern(regexp = "[a-z]{2}", message = "Use a two-letter language code, e.g. en or sw")
    private String language;
}
