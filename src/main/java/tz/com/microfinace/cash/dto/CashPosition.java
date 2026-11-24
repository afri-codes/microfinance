package tz.com.microfinace.cash.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Cash held by a branch right now (subledger). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class CashPosition {
    private UUID branchId;
    private String currency;
    private BigDecimal vaultCash;
    private BigDecimal tillCash;
    private BigDecimal inTransitOut;
    private List<VaultResponse> vaults;
    private List<SessionResponse> openSessions;
    /** The totals in each currency the branch holds (E-30); the fields above are for {@code currency} only. */
    private List<Totals> byCurrency;

    public record Totals(String currency, BigDecimal vaultCash, BigDecimal tillCash, BigDecimal inTransitOut) {
    }
}
