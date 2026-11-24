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
public class BusinessProfileDto {
    @Size(max = 100)
    private String businessType;
    @PositiveOrZero
    private Integer yearsInBusiness;
    @PositiveOrZero
    private BigDecimal monthlyRevenue;
    @PositiveOrZero
    private BigDecimal monthlyExpenses;
    @Size(max = 60)
    private String registrationNo;
}
