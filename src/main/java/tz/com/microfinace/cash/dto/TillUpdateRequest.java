package tz.com.microfinace.cash.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Teller and limits; refused while a session is open. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class TillUpdateRequest {
    @NotBlank @Size(max = 150)
    private String name;
    @NotNull
    private UUID tellerUserId;
    @Positive
    private BigDecimal tillLimit;
    @Positive
    private BigDecimal transactionLimit;
}
