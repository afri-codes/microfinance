package tz.com.microfinace.fraud.controllers;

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
import tz.com.microfinace.fraud.entities.FraudSettings;
import tz.com.microfinace.fraud.services.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Fraud detection and investigation (BP-39, FR-CMP-03): alerts, cases, blacklist, scans and the customer link graph. */
@Tag(name = "Fraud Controller", description = "Fraud alerts and triage, cases with evidence and actions, blacklist, scans, graph analytics")
@RestController
@RequestMapping("/api/fraud")
@RequiredArgsConstructor
public class FraudController {
    private final FraudAlerts alerts;
    private final FraudCases cases;
    private final Blacklist blacklist;
    private final FraudScanner scanner;
    private final FraudGraph graph;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record SettingsRequest(FraudSettings settings, String reason) {
    }

    public record AlertIds(List<UUID> alertIds) {
    }

    @Operation(summary = "Fraud alerts", description = "status OPEN (default, highest score first), DISMISSED, ESCALATED or ALL")
    @Permission(name = "View Fraud Alerts", code = "VIEW_FRAUD_ALERTS")
    @GetMapping("/alerts")
    public ResponseEntity<?> alerts(@RequestParam(required = false) String status, Authentication a) {
        return ok(alerts.alerts(status, ctx(a)));
    }

    @Operation(summary = "A fraud alert", description = "With its evidence")
    @Permission(name = "View Fraud Alert", code = "VIEW_FRAUD_ALERT")
    @GetMapping("/alerts/{id}")
    public ResponseEntity<?> alert(@PathVariable UUID id, Authentication a) {
        return ok(alerts.get(id, ctx(a)));
    }

    @Operation(summary = "Dismiss an alert", description = "Not fraud: the reason feeds rule tuning (false-positive rate)")
    @Permission(name = "Dismiss Fraud Alert", code = "DISMISS_FRAUD_ALERT")
    @PostMapping("/alerts/{id}/dismiss")
    public ResponseEntity<?> dismiss(@PathVariable UUID id, @RequestBody FraudAlerts.Triage body, Authentication a) {
        return ok(alerts.dismiss(id, body, ctx(a)));
    }

    @Operation(summary = "Fraud cases", description = "open=true (default) for the investigators' queue")
    @Permission(name = "View Fraud Cases", code = "VIEW_FRAUD_CASES")
    @GetMapping("/cases")
    public ResponseEntity<?> cases(@RequestParam(defaultValue = "true") boolean open, Authentication a) {
        return ok(cases.cases(open, ctx(a)));
    }

    @Operation(summary = "Open a case", description = "From alerts (their subjects join it) or named subjects; optionally freezing payouts")
    @Permission(name = "Open Fraud Case", code = "OPEN_FRAUD_CASE")
    @PostMapping("/cases")
    public ResponseEntity<?> open(@RequestBody FraudCases.OpenRequest body, Authentication a) {
        return ok(cases.open(body, ctx(a)));
    }

    @Operation(summary = "A case", description = "Subjects, alerts, evidence, actions")
    @Permission(name = "View Fraud Case", code = "VIEW_FRAUD_CASE")
    @GetMapping("/cases/{id}")
    public ResponseEntity<?> fraudCase(@PathVariable UUID id, Authentication a) {
        return ok(cases.get(id, ctx(a)));
    }

    @Operation(summary = "Assign a case", description = "To a user (default: me)")
    @Permission(name = "Assign Fraud Case", code = "ASSIGN_FRAUD_CASE")
    @PostMapping("/cases/{id}/assign")
    public ResponseEntity<?> assign(@PathVariable UUID id, @RequestBody(required = false) Map<String, UUID> body, Authentication a) {
        return ok(cases.assign(id, body == null ? null : body.get("userId"), ctx(a)));
    }

    @Operation(summary = "Add alerts to a case")
    @Permission(name = "Add Alerts To Fraud Case", code = "ADD_ALERTS_TO_FRAUD_CASE")
    @PostMapping("/cases/{id}/alerts")
    public ResponseEntity<?> addAlerts(@PathVariable UUID id, @RequestBody AlertIds body, Authentication a) {
        return ok(cases.addAlerts(id, body == null ? List.of() : body.alertIds(), ctx(a)));
    }

    @Operation(summary = "Add a note or document", description = "fileId for an uploaded document")
    @Permission(name = "Add Fraud Evidence", code = "ADD_FRAUD_EVIDENCE")
    @PostMapping("/cases/{id}/evidence")
    public ResponseEntity<?> note(@PathVariable UUID id, @RequestBody FraudCases.NoteRequest body, Authentication a) {
        return ok(cases.addNote(id, body, ctx(a)));
    }

    @Operation(summary = "Collect the subjects' audit trail", description = "Last 90 days, hashed into the case")
    @Permission(name = "Collect Fraud Audit Trail", code = "COLLECT_FRAUD_AUDIT_TRAIL")
    @PostMapping("/cases/{id}/evidence/audit-trail")
    public ResponseEntity<?> auditTrail(@PathVariable UUID id, Authentication a) {
        return ok(cases.collectAuditTrail(id, ctx(a)));
    }

    @Operation(summary = "Collect devices and GPS", description = "Officers' devices, visits and collections; customers' visits")
    @Permission(name = "Collect Fraud Device Evidence", code = "COLLECT_FRAUD_DEVICE_EVIDENCE")
    @PostMapping("/cases/{id}/evidence/devices")
    public ResponseEntity<?> devices(@PathVariable UUID id, Authentication a) {
        return ok(cases.collectDevices(id, ctx(a)));
    }

    @Operation(summary = "Take an action", description = "FREEZE_DISBURSEMENTS, LIFT_FREEZE, BLOCK_CUSTOMER, REVERSE, RECOVER, HR_LEGAL")
    @Permission(name = "Act On Fraud Case", code = "ACT_ON_FRAUD_CASE")
    @PostMapping("/cases/{id}/actions")
    public ResponseEntity<?> act(@PathVariable UUID id, @RequestBody FraudCases.ActionRequest body, Authentication a) {
        return ok(cases.act(id, body, ctx(a)));
    }

    @Operation(summary = "Close a case", description = "Outcome, root cause, rule tuning; by someone other than the opener; blacklist=true for a confirmed case")
    @Permission(name = "Close Fraud Case", code = "CLOSE_FRAUD_CASE")
    @PostMapping("/cases/{id}/close")
    public ResponseEntity<?> close(@PathVariable UUID id, @RequestBody FraudCases.CloseRequest body, Authentication a) {
        return ok(cases.close(id, body, ctx(a)));
    }

    @Operation(summary = "The internal blacklist", description = "Masked values")
    @Permission(name = "View Fraud Blacklist", code = "VIEW_FRAUD_BLACKLIST")
    @GetMapping("/blacklist")
    public ResponseEntity<?> blacklist(Authentication a) {
        return ok(blacklist.entries(ctx(a)));
    }

    @Operation(summary = "Add to the blacklist", description = "ID_NUMBER or PHONE with the reason")
    @Permission(name = "Add To Fraud Blacklist", code = "ADD_TO_FRAUD_BLACKLIST")
    @PostMapping("/blacklist")
    public ResponseEntity<?> addBlacklist(@RequestBody Blacklist.AddRequest body, Authentication a) {
        return ok(blacklist.add(body, ctx(a)));
    }

    @Operation(summary = "Remove from the blacklist", description = "By someone other than who added it")
    @Permission(name = "Remove From Fraud Blacklist", code = "REMOVE_FROM_FRAUD_BLACKLIST")
    @PostMapping("/blacklist/{id}/remove")
    public ResponseEntity<?> removeBlacklist(@PathVariable UUID id, @RequestBody Blacklist.RemoveRequest body, Authentication a) {
        return ok(blacklist.remove(id, body, ctx(a)));
    }

    @Operation(summary = "Run the scans now", description = "Identity, collections, payments, admin abuse (normally nightly and every minute)")
    @Permission(name = "Run Fraud Scans", code = "RUN_FRAUD_SCANS")
    @PostMapping("/scans")
    public ResponseEntity<?> scan(Authentication a) {
        AuthContext ctx = ctx(a);
        UUID tenantId = ctx.tenantId();
        if (tenantId == null) return ok(List.of());
        return ok(List.of(scanner.identity(tenantId), scanner.collections(tenantId), scanner.payments(tenantId), scanner.adminAbuse()));
    }

    @Operation(summary = "Run the graph analytics", description = "Linked customers: mule rings, ghost borrowers")
    @Permission(name = "Run Fraud Graph", code = "RUN_FRAUD_GRAPH")
    @PostMapping("/graph/run")
    public ResponseEntity<?> runGraph(Authentication a) {
        return ok(graph.run(ctx(a)));
    }

    @Operation(summary = "A customer's linked group", description = "Nodes and links for the graph view")
    @Permission(name = "View Fraud Graph", code = "VIEW_FRAUD_GRAPH")
    @GetMapping("/graph/customers/{id}")
    public ResponseEntity<?> around(@PathVariable UUID id, Authentication a) {
        return ok(graph.around(id, ctx(a)));
    }

    @Operation(summary = "Rule statistics", description = "Alerts per rule, false-positive rate, cases by outcome")
    @Permission(name = "View Fraud Statistics", code = "VIEW_FRAUD_STATISTICS")
    @GetMapping("/stats")
    public ResponseEntity<?> stats(Authentication a) {
        return ok(alerts.stats(ctx(a)));
    }

    @Operation(summary = "Fraud thresholds")
    @Permission(name = "View Fraud Settings", code = "VIEW_FRAUD_SETTINGS")
    @GetMapping("/settings")
    public ResponseEntity<?> settings(Authentication a) {
        AuthContext ctx = ctx(a);
        return ok(alerts.settings(ctx.tenantId()));
    }

    @Operation(summary = "Tune the thresholds", description = "With the reason (e.g. the case that showed it)")
    @Permission(name = "Change Fraud Settings", code = "CHANGE_FRAUD_SETTINGS")
    @PutMapping("/settings")
    public ResponseEntity<?> updateSettings(@RequestBody SettingsRequest body, Authentication a) {
        return ok(alerts.updateSettings(body == null ? null : body.settings(), body == null ? null : body.reason(), ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
