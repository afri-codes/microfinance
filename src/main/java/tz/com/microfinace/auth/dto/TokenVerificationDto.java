package tz.com.microfinace.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

/** Activation by link: the token from the email and the password the user chooses. */
@Data
@AllArgsConstructor
@NoArgsConstructor
@ToString(onlyExplicitlyIncluded = true)
public class TokenVerificationDto {
    @NotBlank(message = "Activation token must be provided")
    private String token;
    @NotBlank(message = "Password must be provided")
    private String newPassword;
}
