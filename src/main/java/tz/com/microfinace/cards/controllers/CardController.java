package tz.com.microfinace.cards.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cards.entities.Card;
import tz.com.microfinace.cards.services.Cards;
import tz.com.microfinace.selfService.entities.CustomerCredential;
import tz.com.microfinace.selfService.services.CustomerAuthService;

import java.util.Map;
import java.util.UUID;

/** Debit cards (E-44) for the institution's staff (programme, issuing, status, settlement) and for the customer in the app (block, channels, limits). */
@Tag(name = "Card Controller", description = "Card programme, issuing through the processor, lost/blocked cards, settlement with the processor; customer card controls")
@RestController
@RequiredArgsConstructor
public class CardController {
    private final Cards service;
    private final tz.com.microfinace.cards.services.CardOperations operations;
    private final CustomerAuthService customerAuth;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record IssueRequest(UUID accountId, String nameOnCard) {
    }

    public record StatusRequest(Card.Status status, String reason) {
    }

    public record CustomerBlock(Boolean block, String pin) {
    }

    @Operation(summary = "The card programme")
    @Permission(name = "View Card Program", code = "VIEW_CARD_PROGRAM")
    @GetMapping("/api/cards/program")
    public ResponseEntity<?> program(Authentication a) {
        return ok(service.programOf(ctx(a)).orElse(null));
    }

    @Operation(summary = "Set up the card programme", description = "Processor, its partner client and issuing URL, limits, home country, branch")
    @Permission(name = "Set Up Card Program", code = "SET_UP_CARD_PROGRAM")
    @PutMapping("/api/cards/program")
    public ResponseEntity<?> setProgram(@RequestBody Cards.ProgramRequest body, Authentication a) {
        return ok(service.program(body, ctx(a)));
    }

    @Operation(summary = "Cards", description = "Optionally of one customer")
    @Permission(name = "View Cards", code = "VIEW_CARDS")
    @GetMapping("/api/cards")
    public ResponseEntity<?> cards(@RequestParam(required = false) UUID customerId, Authentication a) {
        return ok(service.cards(customerId, ctx(a)));
    }

    @Operation(summary = "A card", description = "With its recent authorisations")
    @Permission(name = "View Card", code = "VIEW_CARD")
    @GetMapping("/api/cards/{id}")
    public ResponseEntity<?> card(@PathVariable UUID id, Authentication a) {
        return ok(service.card(id, ctx(a)));
    }

    @Operation(summary = "Issue a card on a savings account", description = "Ordered from the processor; only its token, last four digits and expiry are kept")
    @Permission(name = "Issue Card", code = "ISSUE_CARD")
    @PostMapping("/api/cards")
    public ResponseEntity<?> issue(@RequestBody IssueRequest body, Authentication a) {
        return ok(service.issue(body.accountId(), body.nameOnCard(), ctx(a)));
    }

    @Operation(summary = "Report lost, block, reinstate or close a card")
    @Permission(name = "Change Card Status", code = "CHANGE_CARD_STATUS")
    @PostMapping("/api/cards/{id}/status")
    public ResponseEntity<?> status(@PathVariable UUID id, @RequestBody StatusRequest body, Authentication a) {
        return ok(service.setStatus(id, body.status(), body.reason(), ctx(a)));
    }

    @Operation(summary = "Card settlements with the processor")
    @Permission(name = "View Card Settlements", code = "VIEW_CARD_SETTLEMENTS")
    @GetMapping("/api/cards/settlements")
    public ResponseEntity<?> settlements(Authentication a) {
        return ok(service.settlements(ctx(a)));
    }

    @Operation(summary = "Prepare a settlement", description = "Card payments cleared and not yet settled")
    @Permission(name = "Prepare Card Settlement", code = "PREPARE_CARD_SETTLEMENT")
    @PostMapping("/api/cards/settlements")
    public ResponseEntity<?> prepare(Authentication a) {
        return ok(service.prepareSettlement(ctx(a)));
    }

    @Operation(summary = "Pay a settlement", description = "By someone other than the preparer: Dr card scheme settlement, Cr bank")
    @Permission(name = "Pay Card Settlement", code = "PAY_CARD_SETTLEMENT")
    @PostMapping("/api/cards/settlements/{id}/pay")
    public ResponseEntity<?> pay(@PathVariable UUID id, @RequestBody Map<String, String> body, Authentication a) {
        return ok(service.paySettlement(id, body.get("bankReference"), ctx(a)));
    }

    // ---------------------------------------------------------------- the customer

    @Operation(summary = "My cards (customer)", description = "With recent payments")
    @Permission(name = "Customer Cards", code = "CUSTOMER_CARDS", exempted = true)
    @GetMapping("/api/customer/v1/me/cards")
    public ResponseEntity<?> mine(Authentication a) {
        CustomerCredential c = customerAuth.credentialOf(ctx(a).userId());
        return ok(service.myCards(c.getTenantId(), c.getCustomerId()));
    }

    @Operation(summary = "Block or unblock my card (customer)", description = "Blocking is immediate; unblocking needs the PIN")
    @Permission(name = "Customer Card Block", code = "CUSTOMER_CARD_BLOCK", exempted = true)
    @PostMapping("/api/customer/v1/me/cards/{id}/block")
    public ResponseEntity<?> block(@PathVariable UUID id, @RequestBody CustomerBlock body, Authentication a) {
        CustomerCredential c = customerAuth.credentialOf(ctx(a).userId());
        boolean block = body == null || body.block() == null || body.block();
        if (!block) customerAuth.checkPin(c, body.pin());
        return ok(service.customerBlock(c.getTenantId(), c.getCustomerId(), id, block));
    }

    @Operation(summary = "My card's channels and limits (customer)", description = "POS, online, ATM, abroad; limits up to the programme's")
    @Permission(name = "Customer Card Controls", code = "CUSTOMER_CARD_CONTROLS", exempted = true)
    @PutMapping("/api/customer/v1/me/cards/{id}/controls")
    public ResponseEntity<?> controls(@PathVariable UUID id, @RequestBody Cards.Controls body, Authentication a) {
        CustomerCredential c = customerAuth.credentialOf(ctx(a).userId());
        return ok(service.controls(c.getTenantId(), c.getCustomerId(), id, body));
    }

    public record Note(String note) {
    }

    public record DisputeOutcome(Boolean won, String note) {
    }

    @Operation(summary = "Card fees", description = "Issuance, annual, ATM withdrawal, foreign transaction %, dispute window days")
    @Permission(name = "Set Card Fees", code = "SET_CARD_FEES")
    @PutMapping("/api/cards/program/fees")
    public ResponseEntity<?> fees(@RequestBody Cards.FeesRequest body, Authentication a) {
        return ok(service.fees(body, ctx(a)));
    }

    @Operation(summary = "Fees of a card", description = "Charged, unpaid (tried again daily) or waived")
    @Permission(name = "View Card Fees", code = "VIEW_CARD_FEES")
    @GetMapping("/api/cards/{id}/fees")
    public ResponseEntity<?> cardFees(@PathVariable UUID id, Authentication a) {
        return ok(operations.fees(id, ctx(a)));
    }

    @Operation(summary = "Ask to waive a card fee")
    @Permission(name = "Request Card Fee Waiver", code = "REQUEST_CARD_FEE_WAIVER")
    @PostMapping("/api/cards/fees/{feeId}/waiver")
    public ResponseEntity<?> requestWaiver(@PathVariable UUID feeId, @RequestBody Note body, Authentication a) {
        return ok(operations.requestWaiver(feeId, body == null ? null : body.note(), ctx(a)));
    }

    @Operation(summary = "Approve a fee waiver", description = "By someone other than who asked; a charged fee is refunded")
    @Permission(name = "Approve Card Fee Waiver", code = "APPROVE_CARD_FEE_WAIVER")
    @PostMapping("/api/cards/fees/{feeId}/waiver/approve")
    public ResponseEntity<?> approveWaiver(@PathVariable UUID feeId, Authentication a) {
        return ok(operations.approveWaiver(feeId, ctx(a)));
    }

    @Operation(summary = "Card disputes")
    @Permission(name = "View Card Disputes", code = "VIEW_CARD_DISPUTES")
    @GetMapping("/api/cards/disputes")
    public ResponseEntity<?> disputes(Authentication a) {
        return ok(operations.disputes(ctx(a)));
    }

    @Operation(summary = "Open a dispute", description = "On a cleared payment within the dispute window; sent to the processor")
    @Permission(name = "Open Card Dispute", code = "OPEN_CARD_DISPUTE")
    @PostMapping("/api/cards/disputes")
    public ResponseEntity<?> openDispute(@RequestBody tz.com.microfinace.cards.services.CardOperations.DisputeRequest body, Authentication a) {
        return ok(operations.open(body, ctx(a)));
    }

    @Operation(summary = "Credit the customer while the dispute runs", description = "By someone other than who opened it")
    @Permission(name = "Credit Card Dispute", code = "CREDIT_CARD_DISPUTE")
    @PostMapping("/api/cards/disputes/{id}/provisional-credit")
    public ResponseEntity<?> provisionalCredit(@PathVariable UUID id, Authentication a) {
        return ok(operations.provisionalCredit(id, ctx(a)));
    }

    @Operation(summary = "Record a dispute's outcome", description = "From the processor's letter, by someone other than who opened it")
    @Permission(name = "Decide Card Dispute", code = "DECIDE_CARD_DISPUTE")
    @PostMapping("/api/cards/disputes/{id}/outcome")
    public ResponseEntity<?> outcome(@PathVariable UUID id, @RequestBody DisputeOutcome body, Authentication a) {
        return ok(operations.staffOutcome(id, Boolean.TRUE.equals(body.won()), body.note(), ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
