package tz.com.microfinace.legalRecovery.controllers;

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
import tz.com.microfinace.legalRecovery.entities.LegalCase;
import tz.com.microfinace.legalRecovery.services.LegalRecovery;

import java.util.Map;
import java.util.UUID;

/** Legal escalation, repossession and sale (BP-29). */
@Tag(name = "Legal Recovery Controller", description = "Legal cases: recommendation, approval and assignment, steps, costs, sale, proceeds, shortfall")
@RestController
@RequestMapping("/api/legal-recovery")
@RequiredArgsConstructor
public class LegalRecoveryController {
    private final LegalRecovery service;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record Decision(Boolean approve, LegalCase.Assignee assignee, String assigneeName, String comment) {
    }

    public record CostDecision(Boolean approve, String bankReference) {
    }

    @Operation(summary = "Legal cases")
    @Permission(name = "View Legal Cases", code = "VIEW_LEGAL_CASES")
    @GetMapping("/cases")
    public ResponseEntity<?> cases(Authentication a) {
        return ok(service.cases(ctx(a)));
    }

    @Operation(summary = "A legal case", description = "Steps, costs and what is owed now")
    @Permission(name = "View Legal Case", code = "VIEW_LEGAL_CASE")
    @GetMapping("/cases/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(service.get(id, ctx(a)));
    }

    @Operation(summary = "Recommend legal action", description = "From 90 days past due, once collection actions are on record")
    @Permission(name = "Recommend Legal Action", code = "RECOMMEND_LEGAL_ACTION")
    @PostMapping("/cases")
    public ResponseEntity<?> recommend(@RequestBody LegalRecovery.Recommendation body, Authentication a) {
        return ok(service.recommend(body, ctx(a)));
    }

    @Operation(summary = "Approve and assign, or reject", description = "By legal, someone other than who recommended it")
    @Permission(name = "Decide Legal Action", code = "DECIDE_LEGAL_ACTION")
    @PostMapping("/cases/{id}/decision")
    public ResponseEntity<?> decide(@PathVariable UUID id, @RequestBody Decision body, Authentication a) {
        return ok(service.decide(id, Boolean.TRUE.equals(body.approve()), body.assignee(), body.assigneeName(), body.comment(), ctx(a)));
    }

    @Operation(summary = "Record a step", description = "Notice served, court, repossession (inventory, photos, witnesses), valuation, auction")
    @Permission(name = "Record Legal Step", code = "RECORD_LEGAL_STEP")
    @PostMapping("/cases/{id}/steps")
    public ResponseEntity<?> step(@PathVariable UUID id, @RequestBody LegalRecovery.StepRequest body, Authentication a) {
        return ok(service.step(id, body, ctx(a)));
    }

    @Operation(summary = "Record a cost", description = "Advocate, court, storage, auctioneer; paid on approval")
    @Permission(name = "Record Legal Cost", code = "RECORD_LEGAL_COST")
    @PostMapping("/cases/{id}/costs")
    public ResponseEntity<?> cost(@PathVariable UUID id, @RequestBody LegalRecovery.CostRequest body, Authentication a) {
        return ok(service.recordCost(id, body, ctx(a)));
    }

    @Operation(summary = "Approve and pay, or reject, a cost", description = "By someone other than who recorded it: Dr recoverable recovery costs, Cr bank")
    @Permission(name = "Approve Legal Cost", code = "APPROVE_LEGAL_COST")
    @PostMapping("/costs/{id}/decision")
    public ResponseEntity<?> approveCost(@PathVariable UUID id, @RequestBody CostDecision body, Authentication a) {
        return ok(service.approveCost(id, Boolean.TRUE.equals(body.approve()), body.bankReference(), ctx(a)));
    }

    @Operation(summary = "Record the sale", description = "Proceeds, buyer, date, bank reference")
    @Permission(name = "Record Legal Sale", code = "RECORD_LEGAL_SALE")
    @PostMapping("/cases/{id}/sale")
    public ResponseEntity<?> sale(@PathVariable UUID id, @RequestBody LegalRecovery.SaleRequest body, Authentication a) {
        return ok(service.recordSale(id, body, ctx(a)));
    }

    @Operation(summary = "Approve the sale and apply the proceeds", description = "Costs, then the loan, then the customer's surplus")
    @Permission(name = "Approve Legal Sale", code = "APPROVE_LEGAL_SALE")
    @PostMapping("/cases/{id}/sale/approve")
    public ResponseEntity<?> approveSale(@PathVariable UUID id, Authentication a) {
        return ok(service.approveSale(id, ctx(a)));
    }

    @Operation(summary = "Close the case", description = "Any shortfall: GUARANTORS or WRITE_OFF")
    @Permission(name = "Close Legal Case", code = "CLOSE_LEGAL_CASE")
    @PostMapping("/cases/{id}/close")
    public ResponseEntity<?> close(@PathVariable UUID id, @RequestBody(required = false) Map<String, String> body, Authentication a) {
        return ok(service.close(id, body == null ? null : body.get("shortfallAction"), ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
