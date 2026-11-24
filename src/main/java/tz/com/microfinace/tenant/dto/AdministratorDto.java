package tz.com.microfinace.tenant.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class AdministratorDto {
    @NotBlank
    @Size(max = 200)
    private String name;
    @NotBlank
    @Email
    private String email;
    @Size(max = 30)
    @Pattern(regexp = "\\+?[0-9 ]*", message = "Digits only, optionally starting with +")
    private String phone;
}
