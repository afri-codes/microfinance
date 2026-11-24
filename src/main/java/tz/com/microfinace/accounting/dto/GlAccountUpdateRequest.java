package tz.com.microfinace.accounting.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Name, place in the tree and description; code, type and header flag are fixed once used. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class GlAccountUpdateRequest {
    @NotBlank
    @Size(max = 150)
    private String name;
    private UUID parentId;
    @Size(max = 500)
    private String description;
}
