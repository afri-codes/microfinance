package tz.com.microfinace.tax.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.product.entities.FeeType;
import tz.com.microfinace.tax.services.EInvoicing;
import tz.com.microfinace.tax.services.TaxEngine;
import tz.com.microfinace.tax.services.TaxReturnService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Tax rules, tax lines, e-invoicing and monthly returns (BP-57, FR-FIN-13). */
@Tag(name = "Tax Controller", description = "Tax rules per product, recorded tax lines, electronic receipts, monthly returns")
@RestController
@RequestMapping("/api/tax")
@RequiredArgsConstructor
public class TaxController {
    private final TaxEngine engine;
    private final EInvoicing eInvoicing;
    private final TaxReturnService returns;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Tax rules")
    @Permission(name = "View Tax Rules", code = "VIEW_TAX_RULES")
    @GetMapping("/rules")
    public ResponseEntity<?> rules(Authentication a) {
        return ok(engine.rules(ctx(a)));
    }

    @Operation(summary = "Draft a tax rule", description = "VAT or excise on fees, withholding on savings interest; per product and fee type or for all; a second person approves")
    @Permission(name = "Draft Tax Rule", code = "DRAFT_TAX_RULE")
    @PostMapping("/rules")
    public ResponseEntity<?> draft(@RequestBody TaxEngine.RuleRequest body, Authentication a) {
        return ok(engine.draft(body, ctx(a)));
    }

    @Operation(summary = "Starter rules for the country", description = "Drafts to check with the tax adviser and approve (TZ, KE)")
    @Permission(name = "Draft Starter Tax Rules", code = "DRAFT_STARTER_TAX_RULES")
    @PostMapping("/rules/starter")
    public ResponseEntity<?> starter(Authentication a) {
        return ok(engine.starter(ctx(a)));
    }

    @Operation(summary = "Approve or reject a tax rule", description = "By someone other than the drafter; replaces an active rule of the same scope from its start date")
    @Permission(name = "Approve Tax Rule", code = "APPROVE_TAX_RULE")
    @PostMapping("/rules/{id}/decision")
    public ResponseEntity<?> decide(@PathVariable UUID id, @RequestBody TaxEngine.Decision body, Authentication a) {
        return ok(engine.decide(id, body, ctx(a)));
    }

    @Operation(summary = "End a tax rule", description = "Last day it applies (default today); a draft is withdrawn")
    @Permission(name = "Retire Tax Rule", code = "RETIRE_TAX_RULE")
    @PostMapping("/rules/{id}/retire")
    public ResponseEntity<?> retire(@PathVariable UUID id, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate lastDay,
                                    Authentication a) {
        return ok(engine.retire(id, lastDay, ctx(a)));
    }

    @Operation(summary = "Tax on a fee", description = "What the rules in force charge on a fee of the product")
    @Permission(name = "Quote Tax", code = "QUOTE_TAX")
    @GetMapping("/quote")
    public ResponseEntity<?> quote(@RequestParam(required = false) UUID productId, @RequestParam FeeType feeType, @RequestParam BigDecimal amount,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate on, Authentication a) {
        return ok(engine.quote(productId, feeType, amount, on, ctx(a)));
    }

    @Operation(summary = "Tax registration and e-invoicing")
    @Permission(name = "View Tax Settings", code = "VIEW_TAX_SETTINGS")
    @GetMapping("/settings")
    public ResponseEntity<?> settings(Authentication a) {
        return ok(eInvoicing.settings(ctx(a)));
    }

    @Operation(summary = "Change tax registration and e-invoicing", description = "TIN, VAT number, authority (TRA_EFDMS, KRA_ETIMS), endpoint, device; credentials via integration secrets (tax-authority)")
    @Permission(name = "Change Tax Settings", code = "CHANGE_TAX_SETTINGS")
    @PutMapping("/settings")
    public ResponseEntity<?> updateSettings(@RequestBody EInvoicing.SettingsRequest body, Authentication a) {
        return ok(eInvoicing.update(body, ctx(a)));
    }

    @Operation(summary = "Tax lines of a month", description = "Every posting's tax: base, rate, tax, type, receipt")
    @Permission(name = "View Tax Lines", code = "VIEW_TAX_LINES")
    @GetMapping("/lines")
    public ResponseEntity<?> lines(@RequestParam(required = false) String period, Authentication a) {
        return ok(returns.lines(period, ctx(a)));
    }

    @Operation(summary = "Electronic receipts", description = "Default the last 31 days")
    @Permission(name = "View Fiscal Receipts", code = "VIEW_FISCAL_RECEIPTS")
    @GetMapping("/receipts")
    public ResponseEntity<?> receipts(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, Authentication a) {
        return ok(eInvoicing.receipts(from, to, ctx(a)));
    }

    @Operation(summary = "Send a receipt again", description = "After a refusal was fixed, or now instead of waiting for the retry")
    @Permission(name = "Resubmit Fiscal Receipt", code = "RESUBMIT_FISCAL_RECEIPT")
    @PostMapping("/receipts/{id}/resubmit")
    public ResponseEntity<?> resubmit(@PathVariable UUID id, Authentication a) {
        return ok(eInvoicing.resubmit(id, ctx(a)));
    }

    @Operation(summary = "Tax returns")
    @Permission(name = "View Tax Returns", code = "VIEW_TAX_RETURNS")
    @GetMapping("/returns")
    public ResponseEntity<?> returnsList(Authentication a) {
        return ok(returns.returns(ctx(a)));
    }

    @Operation(summary = "Prepare a monthly return", description = "From the tax lines, reconciled with the GL tax accounts; rebuilt while a draft")
    @Permission(name = "Prepare Tax Return", code = "PREPARE_TAX_RETURN")
    @PostMapping("/returns")
    public ResponseEntity<?> prepare(@RequestBody TaxReturnService.PrepareRequest body, Authentication a) {
        return ok(returns.prepare(body, ctx(a)));
    }

    @Operation(summary = "Approve a return", description = "Not by the preparer, the month closed, a GL difference explained")
    @Permission(name = "Approve Tax Return", code = "APPROVE_TAX_RETURN")
    @PostMapping("/returns/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable UUID id, @RequestBody(required = false) TaxReturnService.ApproveRequest body, Authentication a) {
        return ok(returns.approve(id, body, ctx(a)));
    }

    @Operation(summary = "Record the filing", description = "With the authority's acknowledgement")
    @Permission(name = "File Tax Return", code = "FILE_TAX_RETURN")
    @PostMapping("/returns/{id}/file")
    public ResponseEntity<?> file(@PathVariable UUID id, @RequestBody TaxReturnService.FileRequest body, Authentication a) {
        return ok(returns.file(id, body, ctx(a)));
    }

    @Operation(summary = "Pay a filed return", description = "Dr the tax accounts, Cr the bank account")
    @Permission(name = "Pay Tax Return", code = "PAY_TAX_RETURN")
    @PostMapping("/returns/{id}/pay")
    public ResponseEntity<?> pay(@PathVariable UUID id, @RequestBody TaxReturnService.PayRequest body, Authentication a) {
        return ok(returns.pay(id, body, ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
