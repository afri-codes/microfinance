package tz.com.microfinace.customer.dto;

import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class EmploymentDto {
    @Size(max = 200)
    private String employerName;
    @Size(max = 100)
    private String occupation;
    @PositiveOrZero
    private BigDecimal monthlyIncome;
    /** Optional; false when omitted. */
    private Boolean verified;
}
