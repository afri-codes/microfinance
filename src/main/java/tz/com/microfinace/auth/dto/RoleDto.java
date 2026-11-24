package tz.com.microfinace.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class RoleDto {
    @NotBlank(message = "Role name must be provided")
    @Size(max = 100)
    private String name;
    @Size(max = 255)
    private String description;
}
