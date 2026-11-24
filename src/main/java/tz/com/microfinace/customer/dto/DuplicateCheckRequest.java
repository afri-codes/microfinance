package tz.com.microfinace.customer.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class DuplicateCheckRequest {
    @Size(max = 60)
    private String idNumber;
    @Size(max = 20)
    private String phone;
    @Email
    private String email;
}
