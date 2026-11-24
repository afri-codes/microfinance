package tz.com.microfinace.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Set;
import java.util.UUID;

/** Create or update a staff user. Roles on create wait for approval together with the user. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class UserDto {
    @NotBlank(message = "First name must be provided")
    @Size(max = 100)
    private String firstName;
    @Size(max = 100)
    private String middleName;
    @NotBlank(message = "Last name must be provided")
    @Size(max = 100)
    private String lastName;
    @NotBlank(message = "Email must be provided")
    @Email
    private String email;
    @NotBlank(message = "Mobile Number must be provided")
    @Pattern(regexp = "\\+?[0-9 ]{9,15}", message = "Use digits only, optionally starting with +")
    private String mobileNumber;
    /** Branch the user works at (optional). */
    private UUID branchId;
    /** Role ids; required on create, ignored on update (roles change through PUT /api/users/{id}/roles). */
    private Set<UUID> roleIds;
}
