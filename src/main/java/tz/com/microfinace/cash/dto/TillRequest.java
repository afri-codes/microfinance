package tz.com.microfinace.cash.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A till fed from a vault; branch and currency come from the vault. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class TillRequest {
    @NotNull
    private UUID vaultId;
    @NotBlank @Size(max = 30)
    @Pattern(regexp = "[A-Za-z0-9_-]+", message = "Letters, digits, - and _")
    private String code;
    @NotBlank @Size(max = 150)
    private String name;
    /** The teller who works the till. */
    @NotNull
    private UUID tellerUserId;
    @Positive
    private BigDecimal tillLimit;
    @Positive
    private BigDecimal transactionLimit;
}
