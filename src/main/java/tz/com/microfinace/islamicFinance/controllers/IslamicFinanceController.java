package tz.com.microfinace.islamicFinance.controllers;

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
import tz.com.microfinace.islamicFinance.entities.MurabahaContract;
import tz.com.microfinace.islamicFinance.services.IslamicFinance;

import java.util.Map;
import java.util.UUID;

/** Islamic finance (BP-67): Murabaha contracts from quotation to sale, and the charity fund that receives late charges. */
@Tag(name = "Islamic Finance Controller", description = "Murabaha quotation, promise to purchase, asset purchase and sale; charity fund distributions")
@RestController
@RequestMapping("/api/islamic")
@RequiredArgsConstructor
public class IslamicFinanceController {
    private final IslamicFinance service;
    private final tz.com.microfinace.islamicFinance.services.Mudarabah mudarabah;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Murabaha contracts", description = "Optionally by status")
    @Permission(name = "View Murabaha Contracts", code = "VIEW_MURABAHA_CONTRACTS")
    @GetMapping("/murabaha")
    public ResponseEntity<?> contracts(@RequestParam(required = false) MurabahaContract.Status status, Authentication a) {
        return ok(service.contracts(status, ctx(a)));
    }

    @Operation(summary = "Quote a Murabaha", description = "For a Murabaha application: asset, supplier and quotation; cost and profit are fixed from the application")
    @Permission(name = "Quote Murabaha", code = "QUOTE_MURABAHA")
    @PostMapping("/murabaha")
    public ResponseEntity<?> quote(@RequestBody IslamicFinance.QuoteRequest body, Authentication a) {
        return ok(service.quote(body, ctx(a)));
    }

    @Operation(summary = "A Murabaha contract", description = "With the receivable at the sale price, profit earned and deferred, and late charges given to charity")
    @Permission(name = "View Murabaha Contract", code = "VIEW_MURABAHA_CONTRACT")
    @GetMapping("/murabaha/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(service.get(id, ctx(a)));
    }

    @Operation(summary = "Record the customer's promise to purchase (wa'd)", description = "The signed promise as a file")
    @Permission(name = "Record Murabaha Promise", code = "RECORD_MURABAHA_PROMISE")
    @PostMapping("/murabaha/{id}/promise")
    public ResponseEntity<?> promise(@PathVariable UUID id, @RequestBody Map<String, UUID> body, Authentication a) {
        return ok(service.promise(id, body.get("fileId"), ctx(a)));
    }

    @Operation(summary = "Record the purchase of the asset", description = "Supplier's invoice, delivery or title document, actual or constructive possession")
    @Permission(name = "Record Murabaha Purchase", code = "RECORD_MURABAHA_PURCHASE")
    @PostMapping("/murabaha/{id}/purchase")
    public ResponseEntity<?> purchase(@PathVariable UUID id, @RequestBody IslamicFinance.PurchaseRequest body, Authentication a) {
        return ok(service.recordPurchase(id, body, ctx(a)));
    }

    @Operation(summary = "Approve and pay the purchase", description = "By someone other than who recorded it: Dr assets bought for Murabaha sale, Cr bank")
    @Permission(name = "Approve Murabaha Purchase", code = "APPROVE_MURABAHA_PURCHASE")
    @PostMapping("/murabaha/{id}/purchase/approve")
    public ResponseEntity<?> approvePurchase(@PathVariable UUID id, @RequestBody Map<String, String> body, Authentication a) {
        return ok(service.approvePurchase(id, body.get("bankReference"), ctx(a)));
    }

    @Operation(summary = "Cancel a Murabaha", description = "Only before the institution owns the asset")
    @Permission(name = "Cancel Murabaha", code = "CANCEL_MURABAHA")
    @PostMapping("/murabaha/{id}/cancel")
    public ResponseEntity<?> cancel(@PathVariable UUID id, @RequestBody Map<String, String> body, Authentication a) {
        return ok(service.cancel(id, body.get("reason"), ctx(a)));
    }

    @Operation(summary = "The charity fund", description = "Late charges received on Islamic financing and what was given away")
    @Permission(name = "View Charity Fund", code = "VIEW_CHARITY_FUND")
    @GetMapping("/charity-fund")
    public ResponseEntity<?> charityFund(Authentication a) {
        return ok(service.charityFund(ctx(a)));
    }

    @Operation(summary = "Propose a charity distribution", description = "Amount, beneficiary and purpose; at most what the fund holds")
    @Permission(name = "Propose Charity Distribution", code = "PROPOSE_CHARITY_DISTRIBUTION")
    @PostMapping("/charity-fund/distributions")
    public ResponseEntity<?> propose(@RequestBody IslamicFinance.DistributionRequest body, Authentication a) {
        return ok(service.proposeDistribution(body, ctx(a)));
    }

    @Operation(summary = "Approve and pay, or reject, a charity distribution", description = "By someone other than the proposer: Dr charity fund, Cr bank")
    @Permission(name = "Decide Charity Distribution", code = "DECIDE_CHARITY_DISTRIBUTION")
    @PostMapping("/charity-fund/distributions/{id}/decision")
    public ResponseEntity<?> decide(@PathVariable UUID id, @RequestBody Map<String, Object> body, Authentication a) {
        return ok(service.decideDistribution(id, Boolean.TRUE.equals(body.get("approve")), (String) body.get("bankReference"), (String) body.get("comment"), ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    // ---------------------------------------------------------------- Mudarabah (profit and loss sharing)

    @Operation(summary = "Mudarabah contracts")
    @Permission(name = "View Mudarabah", code = "VIEW_MUDARABAH")
    @GetMapping("/mudarabah")
    public ResponseEntity<?> mudarabahContracts(Authentication a) {
        return ok(mudarabah.contracts(ctx(a)));
    }

    @Operation(summary = "Propose a Mudarabah", description = "Capital, venture, the institution's profit share and the Sharia approval")
    @Permission(name = "Propose Mudarabah", code = "PROPOSE_MUDARABAH")
    @PostMapping("/mudarabah")
    public ResponseEntity<?> proposeMudarabah(@RequestBody tz.com.microfinace.islamicFinance.services.Mudarabah.ProposeRequest body, Authentication a) {
        return ok(mudarabah.propose(body, ctx(a)));
    }

    @Operation(summary = "Approve a Mudarabah and release the capital", description = "approve=false rejects; accountCode is the paying account")
    @Permission(name = "Approve Mudarabah", code = "APPROVE_MUDARABAH")
    @PostMapping("/mudarabah/{id}/decision")
    public ResponseEntity<?> approveMudarabah(@PathVariable UUID id, @RequestParam boolean approve,
                                              @RequestBody(required = false) tz.com.microfinace.islamicFinance.services.Mudarabah.MoneyRequest body, Authentication a) {
        return ok(mudarabah.approve(id, approve, body, ctx(a)));
    }

    @Operation(summary = "Declare a period's result", description = "Revenue, expenses and the evidence file")
    @Permission(name = "Declare Mudarabah Result", code = "DECLARE_MUDARABAH_RESULT")
    @PostMapping("/mudarabah/{id}/declarations")
    public ResponseEntity<?> declareMudarabah(@PathVariable UUID id, @RequestBody tz.com.microfinace.islamicFinance.services.Mudarabah.DeclareRequest body, Authentication a) {
        return ok(mudarabah.declare(id, body, ctx(a)));
    }

    @Operation(summary = "A contract's declarations")
    @Permission(name = "View Mudarabah Declarations", code = "VIEW_MUDARABAH_DECLARATIONS")
    @GetMapping("/mudarabah/{id}/declarations")
    public ResponseEntity<?> mudarabahDeclarations(@PathVariable UUID id, Authentication a) {
        return ok(mudarabah.declarations(id, ctx(a)));
    }

    @Operation(summary = "Verify a declaration", description = "A loss without negligence is borne by the capital; with negligence the customer owes it")
    @Permission(name = "Verify Mudarabah Result", code = "VERIFY_MUDARABAH_RESULT")
    @PostMapping("/mudarabah/declarations/{declarationId}/verify")
    public ResponseEntity<?> verifyMudarabah(@PathVariable UUID declarationId, @RequestParam boolean accept, @RequestParam(defaultValue = "false") boolean negligence,
                                             @RequestParam(required = false) String note, Authentication a) {
        return ok(mudarabah.verify(declarationId, accept, negligence, note, ctx(a)));
    }

    @Operation(summary = "Record the profit share paid")
    @Permission(name = "Settle Mudarabah Profit", code = "SETTLE_MUDARABAH_PROFIT")
    @PostMapping("/mudarabah/declarations/{declarationId}/settle")
    public ResponseEntity<?> settleMudarabah(@PathVariable UUID declarationId, @RequestBody tz.com.microfinace.islamicFinance.services.Mudarabah.MoneyRequest body,
                                             Authentication a) {
        return ok(mudarabah.settleProfit(declarationId, body, ctx(a)));
    }

    @Operation(summary = "Close a Mudarabah", description = "The remaining capital is returned through the named account")
    @Permission(name = "Close Mudarabah", code = "CLOSE_MUDARABAH")
    @PostMapping("/mudarabah/{id}/close")
    public ResponseEntity<?> closeMudarabah(@PathVariable UUID id, @RequestBody tz.com.microfinace.islamicFinance.services.Mudarabah.MoneyRequest body, Authentication a) {
        return ok(mudarabah.close(id, body, ctx(a)));
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
