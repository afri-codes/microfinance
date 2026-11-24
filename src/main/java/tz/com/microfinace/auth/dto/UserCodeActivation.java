package tz.com.microfinace.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

/** Activation by code (SMS/email): email, the 6-digit code and the password the user chooses. */
@Data
@AllArgsConstructor
@NoArgsConstructor
@ToString(onlyExplicitlyIncluded = true)
public class UserCodeActivation {
    @NotBlank
    @ToString.Include
    private String email;
    @NotBlank
    private String code;
    @NotBlank(message = "Password must be provided")
    private String newPassword;
}
