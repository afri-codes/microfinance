package tz.com.microfinace.cash.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Cash sent to another branch's vault (through cash in transit). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class TransferRequest {
    @NotNull
    private UUID toVaultId;
    @NotNull
    @Positive
    @Digits(integer = 17, fraction = 2)
    private BigDecimal amount;
    @Size(max = 300)
    private String narration;
}
