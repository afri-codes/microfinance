package tz.com.microfinace.cards.controllers;

import afriSecurity.annotations.Permission;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.cards.entities.CardAuthorisation;
import tz.com.microfinace.cards.entities.CardProgram;
import tz.com.microfinace.cards.services.Cards;
import tz.com.microfinace.cards.services.Pan;
import tz.com.microfinace.openBanking.entities.ApiClient;
import tz.com.microfinace.openBanking.services.AuthorizationServer;

import java.util.Map;

/**
 * The card processor API (E-44): the processor, signed in with its client credentials (private_key_jwt, DPoP-bound
 * token, scope cards:processor), asks for authorisations in real time and sends clearings and reversals. Cards are
 * named by the processor's token: anything that looks like a card number is refused (PCI DSS).
 */
@Tag(name = "Card Processor API", description = "Authorisations, clearings, reversals by card token; client credentials with DPoP; card numbers refused")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/public/cards/v1/{institution}")
public class CardProcessorApiController {
    static final String SCOPE = "cards:processor";
    private final AuthorizationServer as;
    private final Cards service;
    private final tz.com.microfinace.cards.services.CardOperations operations;

    @Operation(summary = "Authorise a card payment or cash withdrawal", description = "Card token, your authorisation id (idempotent), amount, currency, merchant, MCC, channel, country")
    @Permission(name = "Card Processor Authorisation", code = "CARD_PROCESSOR_AUTHORISATION", exempted = true)
    @PostMapping("/authorisations")
    public Cards.AuthResponse authorise(@PathVariable String institution, @RequestBody Cards.AuthRequest body, @RequestHeader(value = "Authorization", required = false) String auth,
                                        @RequestHeader(value = "DPoP", required = false) String dpop) {
        CardProgram p = program(institution, auth, dpop, "/authorisations");
        noPan(body == null ? null : body.cardToken(), body == null ? null : body.merchant(), body == null ? null : body.authId());
        return service.authorise(p, body);
    }

    @Operation(summary = "Clear an authorisation", description = "The final amount, at most the authorised one; idempotent")
    @Permission(name = "Card Processor Clearing", code = "CARD_PROCESSOR_CLEARING", exempted = true)
    @PostMapping("/clearings")
    public Map<String, Object> clear(@PathVariable String institution, @RequestBody Cards.ClearingRequest body, @RequestHeader(value = "Authorization", required = false) String auth,
                                     @RequestHeader(value = "DPoP", required = false) String dpop) {
        CardProgram p = program(institution, auth, dpop, "/clearings");
        noPan(body == null ? null : body.cardToken(), body == null ? null : body.authId());
        return view(service.clear(p, body));
    }

    @Operation(summary = "Reverse an authorisation", description = "The hold is released; idempotent")
    @Permission(name = "Card Processor Reversal", code = "CARD_PROCESSOR_REVERSAL", exempted = true)
    @PostMapping("/reversals")
    public Map<String, Object> reverse(@PathVariable String institution, @RequestBody Cards.ClearingRequest body, @RequestHeader(value = "Authorization", required = false) String auth,
                                       @RequestHeader(value = "DPoP", required = false) String dpop) {
        CardProgram p = program(institution, auth, dpop, "/reversals");
        noPan(body == null ? null : body.cardToken(), body == null ? null : body.authId());
        return view(service.reverse(p, body));
    }

    @Operation(summary = "A merchant refund", description = "Card token, your refund id (idempotent), the refunded authorisation if known, amount; the customer is credited")
    @Permission(name = "Card Processor Refund", code = "CARD_PROCESSOR_REFUND", exempted = true)
    @PostMapping("/refunds")
    public Map<String, Object> refund(@PathVariable String institution, @RequestBody tz.com.microfinace.cards.services.CardOperations.RefundRequest body,
                                      @RequestHeader(value = "Authorization", required = false) String auth, @RequestHeader(value = "DPoP", required = false) String dpop) {
        CardProgram p = program(institution, auth, dpop, "/refunds");
        noPan(body == null ? null : body.cardToken(), body == null ? null : body.refundId(), body == null ? null : body.merchant());
        var f = operations.refund(p, body);
        return Map.of("refundId", f.getRefundId(), "amount", f.getAmount(), "credited", f.getTransactionId() != null);
    }

    @Operation(summary = "A dispute's outcome", description = "Our dispute number, won (chargeback granted) or not; idempotent")
    @Permission(name = "Card Processor Dispute Outcome", code = "CARD_PROCESSOR_DISPUTE_OUTCOME", exempted = true)
    @PostMapping("/dispute-outcomes")
    public Map<String, Object> outcome(@PathVariable String institution, @RequestBody tz.com.microfinace.cards.services.CardOperations.Outcome body,
                                       @RequestHeader(value = "Authorization", required = false) String auth, @RequestHeader(value = "DPoP", required = false) String dpop) {
        CardProgram p = program(institution, auth, dpop, "/dispute-outcomes");
        var d = operations.processorOutcome(p, body);
        return Map.of("disputeNo", d.getDisputeNo(), "status", d.getStatus());
    }

    private CardProgram program(String institution, String auth, String dpop, String rest) {
        ApiClient client = as.clientAccess(auth, dpop, "POST", as.publicUrl("/api/public/cards/v1/" + institution + rest), SCOPE);
        as.requireEnvironment(client, institution);
        return service.programOfProcessor(as.institution(institution), client);
    }

    /** PCI DSS: a card number is never accepted (nor stored, nor logged): send the token. */
    private static void noPan(String... fields) {
        for (String f : fields) {
            if (Pan.containsPan(f)) throw new AfriException("Card numbers are not accepted: send the card token", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private static Map<String, Object> view(CardAuthorisation a) {
        return Map.of("authId", a.getAuthId(), "status", a.getStatus(), "billedAmount", a.getBilledAmount(),
                "clearedAmount", a.getClearedAmount() == null ? 0 : a.getClearedAmount());
    }
}
