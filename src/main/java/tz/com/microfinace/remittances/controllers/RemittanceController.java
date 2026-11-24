package tz.com.microfinace.remittances.controllers;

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
import tz.com.microfinace.remittances.entities.Remittance;
import tz.com.microfinace.remittances.entities.RemittancePartner;
import tz.com.microfinace.remittances.services.Remittances;

import java.util.UUID;

/** Cross-border remittances (BP-59) for the institution's staff: partners, the remittance queue, compliance decisions, sending for a customer. */
@Tag(name = "Remittance Controller", description = "Remittance partners, inbound queue (held for data or screening), compliance release or return, outbound remittances")
@RestController
@RequestMapping("/api/remittances")
@RequiredArgsConstructor
public class RemittanceController {
    private final Remittances service;
    private final tz.com.microfinace.remittances.services.PartnerReconciliation reconciliation;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record PartnerDecision(RemittancePartner.Status status) {
    }

    public record Decision(Boolean release, String reason) {
    }

    public record Approval(Boolean approve, String reason) {
    }

    @Operation(summary = "Remittance partners")
    @Permission(name = "View Remittance Partners", code = "VIEW_REMITTANCE_PARTNERS")
    @GetMapping("/partners")
    public ResponseEntity<?> partners(Authentication a) {
        return ok(service.partners(ctx(a)));
    }

    @Operation(summary = "Propose a partner", description = "Licence, partner client, settlement account, currencies, endpoint, fees")
    @Permission(name = "Propose Remittance Partner", code = "PROPOSE_REMITTANCE_PARTNER")
    @PostMapping("/partners")
    public ResponseEntity<?> propose(@RequestBody Remittances.PartnerRequest body, Authentication a) {
        return ok(service.propose(body, ctx(a)));
    }

    @Operation(summary = "Approve, suspend or reinstate a partner", description = "Approval by someone other than the proposer")
    @Permission(name = "Decide Remittance Partner", code = "DECIDE_REMITTANCE_PARTNER")
    @PostMapping("/partners/{id}/decision")
    public ResponseEntity<?> decidePartner(@PathVariable UUID id, @RequestBody PartnerDecision body, Authentication a) {
        return ok(service.decide(id, body.status(), ctx(a)));
    }

    @Operation(summary = "Remittances", description = "Optionally by status, e.g. HELD_SCREENING for compliance or HELD_INFORMATION")
    @Permission(name = "View Remittances", code = "VIEW_REMITTANCES")
    @GetMapping
    public ResponseEntity<?> list(@RequestParam(required = false) Remittance.Status status, Authentication a) {
        return ok(service.remittances(status, ctx(a)));
    }

    @Operation(summary = "A remittance", description = "With the originator's and beneficiary's data (R.16)")
    @Permission(name = "View Remittance", code = "VIEW_REMITTANCE")
    @GetMapping("/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(service.get(id, ctx(a)));
    }

    @Operation(summary = "Release or return a held remittance (compliance)", description = "A false screening match is released and credited; otherwise returned to the partner")
    @Permission(name = "Decide Held Remittance", code = "DECIDE_HELD_REMITTANCE")
    @PostMapping("/{id}/decision")
    public ResponseEntity<?> decide(@PathVariable UUID id, @RequestBody Decision body, Authentication a) {
        return ok(service.decide(id, Boolean.TRUE.equals(body.release()), body.reason(), ctx(a)));
    }

    @Operation(summary = "Send a remittance for a customer", description = "From the customer's account; originator data from KYC; fee and rate quoted now")
    @Permission(name = "Send Remittance", code = "SEND_REMITTANCE")
    @PostMapping("/outbound")
    public ResponseEntity<?> send(@RequestBody Remittances.Outbound body, Authentication a) {
        return ok(service.send(body, ctx(a)));
    }

    @Operation(summary = "Approve or reject an outbound remittance", description = "By someone other than who recorded it: debits the account and instructs the partner")
    @Permission(name = "Approve Remittance", code = "APPROVE_REMITTANCE")
    @PostMapping("/{id}/approval")
    public ResponseEntity<?> approve(@PathVariable UUID id, @RequestBody Approval body, Authentication a) {
        return ok(service.approveOutbound(id, Boolean.TRUE.equals(body.approve()), body.reason(), ctx(a)));
    }

    public record SettlementDecision(Boolean approve) {
    }

    public record Resolution(Integer line, String note) {
    }

    @Operation(summary = "Our position with a partner", description = "What the partner owes us per currency (negative: what we owe it), from remittances and settlements")
    @Permission(name = "View Partner Position", code = "VIEW_PARTNER_POSITION")
    @GetMapping("/partners/{id}/position")
    public ResponseEntity<?> position(@PathVariable UUID id, Authentication a) {
        return ok(reconciliation.position(id, ctx(a)));
    }

    @Operation(summary = "Partner settlements")
    @Permission(name = "View Partner Settlements", code = "VIEW_PARTNER_SETTLEMENTS")
    @GetMapping("/partner-settlements")
    public ResponseEntity<?> settlements(Authentication a) {
        return ok(reconciliation.settlements(ctx(a)));
    }

    @Operation(summary = "Record a settlement with a partner", description = "RECEIVED from it or PAID to it, amount, currency, value date, bank reference")
    @Permission(name = "Record Partner Settlement", code = "RECORD_PARTNER_SETTLEMENT")
    @PostMapping("/partner-settlements")
    public ResponseEntity<?> recordSettlement(@RequestBody tz.com.microfinace.remittances.services.PartnerReconciliation.SettlementRequest body, Authentication a) {
        return ok(reconciliation.record(body, ctx(a)));
    }

    @Operation(summary = "Post or reject a settlement", description = "By someone other than who recorded it: bank against the partner settlement account")
    @Permission(name = "Approve Partner Settlement", code = "APPROVE_PARTNER_SETTLEMENT")
    @PostMapping("/partner-settlements/{id}/decision")
    public ResponseEntity<?> decideSettlement(@PathVariable UUID id, @RequestBody SettlementDecision body, Authentication a) {
        return ok(reconciliation.decide(id, Boolean.TRUE.equals(body.approve()), ctx(a)));
    }

    @Operation(summary = "Partner statements")
    @Permission(name = "View Partner Statements", code = "VIEW_PARTNER_STATEMENTS")
    @GetMapping("/partner-statements")
    public ResponseEntity<?> statements(Authentication a) {
        return ok(reconciliation.statements(ctx(a)));
    }

    @Operation(summary = "Reconcile a partner statement", description = "Lines by reference (amount from our side: + the partner owes us more); breaks and the balance difference are listed")
    @Permission(name = "Reconcile Partner Statement", code = "RECONCILE_PARTNER_STATEMENT")
    @PostMapping("/partner-statements")
    public ResponseEntity<?> reconcile(@RequestBody tz.com.microfinace.remittances.services.PartnerReconciliation.StatementRequest body, Authentication a) {
        return ok(reconciliation.reconcile(body, ctx(a)));
    }

    @Operation(summary = "Explain a break", description = "By someone other than who imported the statement")
    @Permission(name = "Resolve Partner Statement Break", code = "RESOLVE_PARTNER_STATEMENT_BREAK")
    @PostMapping("/partner-statements/{id}/resolutions")
    public ResponseEntity<?> resolve(@PathVariable UUID id, @RequestBody Resolution body, Authentication a) {
        return ok(reconciliation.resolve(id, body.line() == null ? -1 : body.line(), body.note(), ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
