package tz.com.microfinace.accounting.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** One line: either a debit or a credit. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class JournalLineRequest {
    @NotBlank
    @Size(max = 40)
    private String accountCode;
    /** Branch or office the amount belongs to. */
    @NotNull
    private UUID orgUnitId;
    @PositiveOrZero
    @Digits(integer = 17, fraction = 2)
    private BigDecimal debit;
    @PositiveOrZero
    @Digits(integer = 17, fraction = 2)
    private BigDecimal credit;
    private UUID productId;
    private UUID customerId;
    @Size(max = 300)
    private String narration;
}
