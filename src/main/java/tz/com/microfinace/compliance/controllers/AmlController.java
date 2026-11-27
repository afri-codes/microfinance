package tz.com.microfinace.compliance.controllers;

import tz.com.microfinace.auth.services.RequiresStepUp;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.compliance.dto.AmlDtos;
import tz.com.microfinace.compliance.entities.AlertStatus;
import tz.com.microfinace.compliance.entities.HoldState;
import tz.com.microfinace.compliance.services.AmlService;

import java.util.UUID;

/** AML monitoring (BP-38, BP-61, API /aml, W-70): scenario settings, the alert queue, held payments, cases, goAML STRs. */
@Tag(name = "AML Controller", description = "Real-time AML alerts and held payments; cases with four-eyes closure; STRs in goAML")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/aml")
public class AmlController {
    private final AmlService amlService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "AML scenario settings", description = "Thresholds, scores and the change waiting for approval (BR-38)")
    @Permission(name = "View AML Settings", code = "VIEW_AML_SETTINGS")
    @GetMapping("/settings")
    public ResponseEntity<?> settings(Authentication a) {
        return apiResponseUtil.getResponse(amlService.settings(ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Propose an AML rule change", description = "Takes effect when someone else approves it")
    @Permission(name = "Propose AML Settings", code = "PROPOSE_AML_SETTINGS")
    @PutMapping("/settings")
    public ResponseEntity<?> propose(@RequestBody AmlDtos.Settings request, Authentication a) {
        return apiResponseUtil.getResponse(amlService.proposeSettings(request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve the AML rule change", description = "A new rule version")
    @Permission(name = "Approve AML Settings", code = "APPROVE_AML_SETTINGS")
    @PostMapping("/settings/approve")
    public ResponseEntity<?> approveSettings(Authentication a) {
        return apiResponseUtil.getResponse(amlService.approveSettings(ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "AML alerts", description = "Held payments first, then by score; filter by status and hold state")
    @Permission(name = "View AML Alerts", code = "VIEW_AML_ALERTS")
    @GetMapping("/alerts")
    public ResponseEntity<?> alerts(@RequestParam(required = false) AlertStatus status, @RequestParam(required = false) HoldState hold, Pageable pageable,
                                    Authentication a) {
        return apiResponseUtil.getResponse(amlService.alerts(status, hold, pageable, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "An alert", description = "With the customer's transactions of the 30 days before it; the view is audited")
    @Permission(name = "View AML Alert", code = "VIEW_AML_ALERT")
    @GetMapping("/alerts/{id}")
    public ResponseEntity<?> alert(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(amlService.alert(id, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Decide an alert", description = "CLEAR (false positive), ESCALATE to a case, RELEASE or BLOCK a held payment; reason required")
    @Permission(name = "Decide AML Alert", code = "DECIDE_AML_ALERT")
    @PostMapping("/alerts/{id}/decision")
    public ResponseEntity<?> decide(@PathVariable UUID id, @RequestBody AmlDtos.DecisionRequest request, Authentication a) {
        return apiResponseUtil.getResponse(amlService.decide(id, request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "AML cases", description = "Open ones, or closed=true")
    @Permission(name = "View AML Cases", code = "VIEW_AML_CASES")
    @GetMapping("/cases")
    public ResponseEntity<?> cases(@RequestParam(defaultValue = "false") boolean closed, Pageable pageable, Authentication a) {
        return apiResponseUtil.getResponse(amlService.cases(closed, pageable, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "A case", description = "Customer risk, alerts, the transaction pattern and STRs; the view is audited")
    @Permission(name = "View AML Case", code = "VIEW_AML_CASE")
    @GetMapping("/cases/{id}")
    public ResponseEntity<?> amlCase(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(amlService.amlCase(id, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Add an investigation note")
    @Permission(name = "Note AML Case", code = "NOTE_AML_CASE")
    @PostMapping("/cases/{id}/notes")
    public ResponseEntity<?> note(@PathVariable UUID id, @RequestBody AmlDtos.NoteRequest request, Authentication a) {
        return apiResponseUtil.getResponse(amlService.addNote(id, request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Propose closing a case", description = "Outcome and reason; another person confirms")
    @Permission(name = "Close AML Case", code = "CLOSE_AML_CASE")
    @PostMapping("/cases/{id}/close")
    public ResponseEntity<?> close(@PathVariable UUID id, @RequestBody AmlDtos.ClosureRequest request, Authentication a) {
        return apiResponseUtil.getResponse(amlService.proposeClosure(id, request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Confirm a case closure", description = "Four-eyes: by someone other than who proposed it")
    @Permission(name = "Approve AML Case Closure", code = "APPROVE_AML_CASE_CLOSURE")
    @PostMapping("/cases/{id}/close/approve")
    public ResponseEntity<?> approveClose(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(amlService.approveClosure(id, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Send a proposed closure back", description = "With the reason; the case stays open")
    @Permission(name = "Reject AML Case Closure", code = "REJECT_AML_CASE_CLOSURE")
    @PostMapping("/cases/{id}/close/reject")
    public ResponseEntity<?> rejectClose(@PathVariable UUID id, @RequestBody AmlDtos.NoteRequest request, Authentication a) {
        return apiResponseUtil.getResponse(amlService.rejectClosure(id, request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Generate the goAML STR", description = "From the case's transactions and the customer")
    @Permission(name = "Generate STR", code = "GENERATE_STR")
    @PostMapping("/cases/{id}/str")
    public ResponseEntity<?> str(@PathVariable UUID id, @RequestBody AmlDtos.StrRequest request, Authentication a) {
        return apiResponseUtil.getResponse(amlService.generateStr(id, request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Download the STR XML", description = "goAML file for the FIU portal; the download is audited")
    @RequiresStepUp
    @Permission(name = "Export STR", code = "EXPORT_STR")
    @GetMapping("/str/{id}/xml")
    public ResponseEntity<String> strXml(@PathVariable UUID id, Authentication a) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_XML)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"str-" + id + ".xml\"").body(amlService.strXml(id, ctx(a)));
    }

    @Operation(summary = "Record the STR as filed", description = "The FIU's reference; by someone other than its author (the MLRO)")
    @Permission(name = "File STR", code = "FILE_STR")
    @PostMapping("/str/{id}/submitted")
    public ResponseEntity<?> submitted(@PathVariable UUID id, @RequestBody AmlDtos.SubmittedRequest request, Authentication a) {
        return apiResponseUtil.getResponse(amlService.submitted(id, request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "AML KPIs", description = "Alerts per 1,000 transactions, false positives, held items and STRs over a number of days")
    @Permission(name = "View AML KPIs", code = "VIEW_AML_KPIS")
    @GetMapping("/kpis")
    public ResponseEntity<?> kpis(@RequestParam(defaultValue = "30") int days, Authentication a) {
        return apiResponseUtil.getResponse(amlService.kpis(days, ctx(a)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
