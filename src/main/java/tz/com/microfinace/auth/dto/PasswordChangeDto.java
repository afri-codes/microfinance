package tz.com.microfinace.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

/** resetToken + newPassword for a reset; oldPassword + newPassword for a change while signed in. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@ToString(onlyExplicitlyIncluded = true)
public class PasswordChangeDto {
    private String resetToken;
    private String oldPassword;
    private String newPassword;
}
