package tz.com.microfinace.customer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class HouseholdMemberDto {
    @NotBlank
    @Size(max = 60)
    private String relationship;
    @Size(max = 20)
    private String ageBand;
    @PositiveOrZero
    private BigDecimal monthlyIncomeContribution;
}
