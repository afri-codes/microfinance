package tz.com.microfinace.fieldOps.dto;

import jakarta.validation.constraints.Size;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ReasonDto {
    @Size(max = 500)
    private String reason;
}
