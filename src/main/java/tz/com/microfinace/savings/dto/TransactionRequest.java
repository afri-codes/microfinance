package tz.com.microfinace.savings.dto;

import jakarta.validation.constraints.*;
import tz.com.microfinace.savings.entities.Channel;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A deposit or withdrawal. Send an Idempotency-Key header (or an externalRef) so a retry is not posted twice. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class TransactionRequest {
    @NotNull
    @Positive
    @Digits(integer = 17, fraction = 2)
    private BigDecimal amount;
    /** CASH, MOBILE_MONEY or BANK. */
    @NotNull
    private Channel channel;
    /** Receipt or reference of the channel; required for mobile money and bank. */
    @Size(max = 100)
    private String externalRef;
    @Size(max = 300)
    private String narration;
    /** Required for cash deposits from the institution's large-cash threshold. */
    @Size(max = 300)
    private String sourceOfFunds;
    /** Withdrawals from accounts operated by all joint holders: the holders who signed. */
    private Set<UUID> signedBy;
    /** Currency of the money received, when not the account's (bank transfers only); converted at the published rate plus the spread (BP-53). */
    @jakarta.validation.constraints.Pattern(regexp = "[A-Z]{3}", message = "Use an ISO 4217 code, e.g. USD")
    private String currency;
    /** Payee (withdrawals) or sender (deposits) when known: screened against the sanctions lists (BP-61 step 3). */
    @Size(max = 200)
    private String counterpartyName;

    public TransactionRequest(BigDecimal amount, Channel channel, String externalRef, String narration, String sourceOfFunds, Set<UUID> signedBy,
                              String currency) {
        this(amount, channel, externalRef, narration, sourceOfFunds, signedBy, currency, null);
    }
}
