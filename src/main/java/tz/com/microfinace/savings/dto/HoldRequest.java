package tz.com.microfinace.savings.dto;

import jakarta.validation.constraints.*;
import tz.com.microfinace.savings.entities.HoldType;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class HoldRequest {
    @NotNull
    private HoldType type;
    /** Required for HOLD and LIEN; empty for FREEZE. */
    @Positive
    @Digits(integer = 17, fraction = 2)
    private BigDecimal amount;
    @NotBlank
    @Size(max = 500)
    private String reason;
    /** e.g. COURT_ORDER, AML_CASE, LOAN, CUSTOMER_REQUEST. */
    @Size(max = 40)
    private String referenceType;
    @Size(max = 100)
    private String referenceId;
    @Future
    private LocalDate expiresOn;
}
