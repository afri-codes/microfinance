package tz.com.microfinace.customer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tz.com.microfinace.customer.entities.ContactType;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ContactDto {
    @NotNull
    private ContactType type;
    @NotBlank
    @Size(max = 200)
    private String name;
    @Size(max = 20)
    private String phone;
    @Size(max = 60)
    private String relationship;
}
