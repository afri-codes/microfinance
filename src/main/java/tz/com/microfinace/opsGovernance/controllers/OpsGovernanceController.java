package tz.com.microfinace.opsGovernance.controllers;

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
import tz.com.microfinace.opsGovernance.entities.RegulatoryReport;
import tz.com.microfinace.opsGovernance.services.*;

import java.util.Map;
import java.util.UUID;

/**
 * Platform operations governance (BP-74, BP-75, BP-77, BP-78; API /incidents, /controls, /evidence): incidents,
 * integrity checks, service tiers and resilience tests, the control library and its evidence, releases, trust documents.
 */
@Tag(name = "Ops Governance Controller", description = "Incidents, resilience, control evidence, secure release and the trust portal (platform)")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/platform")
public class OpsGovernanceController {
    private final IncidentService incidentService;
    private final IntegrityCheck integrityCheck;
    private final ResilienceService resilienceService;
    private final ControlService controlService;
    private final ReleaseService releaseService;
    private final TrustService trustService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    // ---------------------------------------------------------------- incidents (BP-74)

    @Operation(summary = "Log an incident", description = "Starts the timeline and the recovery checklist")
    @Permission(name = "Log Incident", code = "LOG_INCIDENT")
    @PostMapping("/incidents")
    public ResponseEntity<?> detect(@RequestBody IncidentService.DetectRequest request, Authentication a) {
        return ok(incidentService.detect(request, ctx(a)));
    }

    @Operation(summary = "Incidents", description = "Not closed, or all=true for the last 100")
    @Permission(name = "View Incidents", code = "VIEW_INCIDENTS")
    @GetMapping("/incidents")
    public ResponseEntity<?> incidents(@RequestParam(defaultValue = "false") boolean all, Authentication a) {
        return ok(incidentService.list(all, ctx(a)));
    }

    @Operation(summary = "An incident", description = "Classification, timeline, checklist, actions and regulatory reports")
    @Permission(name = "View Incident", code = "VIEW_INCIDENT")
    @GetMapping("/incidents/{id}")
    public ResponseEntity<?> incident(@PathVariable UUID id, Authentication a) {
        return ok(incidentService.get(id, ctx(a)));
    }

    @Operation(summary = "Classify", description = "Affected institutions and customers, data lost, money at risk, reputation; MAJOR when a criterion is met")
    @Permission(name = "Classify Incident", code = "CLASSIFY_INCIDENT")
    @PostMapping("/incidents/{id}/classification")
    public ResponseEntity<?> classify(@PathVariable UUID id, @RequestBody IncidentService.ClassifyRequest request, Authentication a) {
        return ok(incidentService.classify(id, request, ctx(a)));
    }

    @Operation(summary = "Update", description = "Timeline entry, public message, MITIGATED or RESOLVED")
    @Permission(name = "Update Incident", code = "UPDATE_INCIDENT")
    @PostMapping("/incidents/{id}/updates")
    public ResponseEntity<?> update(@PathVariable UUID id, @RequestBody IncidentService.UpdateRequest request, Authentication a) {
        return ok(incidentService.update(id, request, ctx(a)));
    }

    @Operation(summary = "Complete a checklist step or action")
    @Permission(name = "Complete Incident Task", code = "COMPLETE_INCIDENT_TASK")
    @PostMapping("/incidents/{id}/tasks/{taskId}/done")
    public ResponseEntity<?> taskDone(@PathVariable UUID id, @PathVariable UUID taskId, @RequestBody IncidentService.TaskDone request, Authentication a) {
        return ok(incidentService.taskDone(id, taskId, request, ctx(a)));
    }

    @Operation(summary = "Verify integrity for the incident", description = "Runs the integrity check and ticks the integrity and reconciliation steps when it passes")
    @Permission(name = "Verify Incident Integrity", code = "VERIFY_INCIDENT_INTEGRITY")
    @PostMapping("/incidents/{id}/integrity-check")
    public ResponseEntity<?> verify(@PathVariable UUID id, Authentication a) {
        return ok(incidentService.verifyIntegrity(id, ctx(a)));
    }

    @Operation(summary = "Draft regulatory reports", description = "INITIAL, INTERMEDIATE or FINAL for every affected institution")
    @Permission(name = "Draft Incident Reports", code = "DRAFT_INCIDENT_REPORTS")
    @PostMapping("/incidents/{id}/reports")
    public ResponseEntity<?> reports(@PathVariable UUID id, @RequestParam RegulatoryReport.Stage stage, Authentication a) {
        return ok(incidentService.report(id, stage, ctx(a)));
    }

    @Operation(summary = "Post-incident review", description = "Root cause and actions with owners and due dates")
    @Permission(name = "Review Incident", code = "REVIEW_INCIDENT")
    @PostMapping("/incidents/{id}/review")
    public ResponseEntity<?> review(@PathVariable UUID id, @RequestBody IncidentService.ReviewRequest request, Authentication a) {
        return ok(incidentService.review(id, request, ctx(a)));
    }

    @Operation(summary = "Close", description = "Resolved, reviewed, every step and action done; final reports drafted for major incidents")
    @Permission(name = "Close Incident", code = "CLOSE_INCIDENT")
    @PostMapping("/incidents/{id}/close")
    public ResponseEntity<?> close(@PathVariable UUID id, Authentication a) {
        return ok(incidentService.close(id, ctx(a)));
    }

    @Operation(summary = "Run the integrity check", description = "Ledgers, audit chains, reconciliation for every institution; a failure raises an incident")
    @Permission(name = "Run Integrity Check", code = "RUN_INTEGRITY_CHECK")
    @PostMapping("/integrity-checks")
    public ResponseEntity<?> integrity(Authentication a) {
        IncidentService.requirePlatform(ctx(a));
        return ok(integrityCheck.run(true));
    }

    // ---------------------------------------------------------------- resilience (BP-75)

    @Operation(summary = "Service tiers", description = "RPO and RTO targets and the services in each tier")
    @Permission(name = "View Service Tiers", code = "VIEW_SERVICE_TIERS")
    @GetMapping("/service-tiers")
    public ResponseEntity<?> tiers() {
        return ok(resilienceService.tiers());
    }

    @Operation(summary = "Record a resilience test", description = "Judged against the tier's targets; failover and chaos tests run the integrity check")
    @Permission(name = "Record Resilience Test", code = "RECORD_RESILIENCE_TEST")
    @PostMapping("/resilience-tests")
    public ResponseEntity<?> record(@RequestBody ResilienceService.TestRequest request, Authentication a) {
        return ok(resilienceService.record(request, ctx(a)));
    }

    @Operation(summary = "Resilience tests", description = "Latest first")
    @Permission(name = "View Resilience Tests", code = "VIEW_RESILIENCE_TESTS")
    @GetMapping("/resilience-tests")
    public ResponseEntity<?> tests() {
        return ok(resilienceService.tests());
    }

    @Operation(summary = "Resilience test schedule", description = "Each test type's frequency, last pass and next due date")
    @Permission(name = "View Resilience Schedule", code = "VIEW_RESILIENCE_SCHEDULE")
    @GetMapping("/resilience-tests/schedule")
    public ResponseEntity<?> schedule() {
        return ok(resilienceService.schedule());
    }

    // ---------------------------------------------------------------- controls and evidence (BP-77)

    @Operation(summary = "Control library", description = "Each control with its frameworks, status, latest evidence and open tasks")
    @Permission(name = "View Controls", code = "VIEW_CONTROLS")
    @GetMapping("/controls")
    public ResponseEntity<?> controls() {
        return ok(controlService.list());
    }

    @Operation(summary = "Framework coverage", description = "Per framework, controls passing, failing, without evidence or stale")
    @Permission(name = "View Framework Coverage", code = "VIEW_FRAMEWORK_COVERAGE")
    @GetMapping("/controls/frameworks")
    public ResponseEntity<?> frameworks() {
        return ok(controlService.frameworks());
    }

    @Operation(summary = "Collect evidence now", description = "Runs every automatic collector, as the nightly job does")
    @Permission(name = "Collect Control Evidence", code = "COLLECT_CONTROL_EVIDENCE")
    @PostMapping("/controls/collect")
    public ResponseEntity<?> collect(Authentication a) {
        AuthContext c = ctx(a);
        IncidentService.requirePlatform(c);
        return ok(controlService.collect(c.userId()));
    }

    @Operation(summary = "Evidence of a control", description = "Latest 50")
    @Permission(name = "View Control Evidence", code = "VIEW_CONTROL_EVIDENCE")
    @GetMapping("/controls/{code}/evidence")
    public ResponseEntity<?> evidence(@PathVariable String code) {
        return ok(controlService.evidence(code));
    }

    @Operation(summary = "Add evidence", description = "From the control owner (MANUAL) or internal audit (INTERNAL_AUDIT), with a file")
    @Permission(name = "Add Control Evidence", code = "ADD_CONTROL_EVIDENCE")
    @PostMapping("/controls/{code}/evidence")
    public ResponseEntity<?> addEvidence(@PathVariable String code, @RequestBody ControlService.ManualEvidence request, Authentication a) {
        return ok(controlService.addEvidence(code, request, ctx(a)));
    }

    @Operation(summary = "Assign a control owner")
    @Permission(name = "Assign Control Owner", code = "ASSIGN_CONTROL_OWNER")
    @PutMapping("/controls/{code}/owner")
    public ResponseEntity<?> owner(@PathVariable String code, @RequestBody Map<String, UUID> request, Authentication a) {
        return ok(controlService.assignOwner(code, request.get("owner"), ctx(a)));
    }

    @Operation(summary = "CONTROL_FAILED tasks", description = "Open, by due date")
    @Permission(name = "View Control Tasks", code = "VIEW_CONTROL_TASKS")
    @GetMapping("/controls/tasks")
    public ResponseEntity<?> tasks() {
        return ok(controlService.openTasks());
    }

    // ---------------------------------------------------------------- releases (BP-78)

    @Operation(summary = "Register a release", description = "By CI: tests, scans, review, signed image and SBOM")
    @Permission(name = "Register Release", code = "REGISTER_RELEASE")
    @PostMapping("/releases")
    public ResponseEntity<?> register(@RequestBody ReleaseService.ReleaseRequest request, Authentication a) {
        return ok(releaseService.register(request, ctx(a)));
    }

    @Operation(summary = "Releases", description = "Latest 50 with their gate failures")
    @Permission(name = "View Releases", code = "VIEW_RELEASES")
    @GetMapping("/releases")
    public ResponseEntity<?> releases(Authentication a) {
        return ok(releaseService.list(ctx(a)));
    }

    @Operation(summary = "Approve for production", description = "Gates passed, or a waiver for a waivable failure")
    @Permission(name = "Approve Release", code = "APPROVE_RELEASE")
    @PostMapping("/releases/{version}/approve")
    public ResponseEntity<?> approve(@PathVariable String version, @RequestBody(required = false) Map<String, String> request, Authentication a) {
        return ok(releaseService.approve(version, request == null ? null : request.get("waiver"), ctx(a)));
    }

    @Operation(summary = "Reject a release")
    @Permission(name = "Reject Release", code = "REJECT_RELEASE")
    @PostMapping("/releases/{version}/reject")
    public ResponseEntity<?> reject(@PathVariable String version, @RequestBody Map<String, String> request, Authentication a) {
        return ok(releaseService.reject(version, request.get("reason"), ctx(a)));
    }

    @Operation(summary = "Report the deployment", description = "By the deployment pipeline; approved releases only")
    @Permission(name = "Report Release Deployment", code = "REPORT_RELEASE_DEPLOYMENT")
    @PostMapping("/releases/{version}/deployed")
    public ResponseEntity<?> deployed(@PathVariable String version, Authentication a) {
        return ok(releaseService.deployed(version, ctx(a)));
    }

    @Operation(summary = "Report a rollback")
    @Permission(name = "Report Release Rollback", code = "REPORT_RELEASE_ROLLBACK")
    @PostMapping("/releases/{version}/rolled-back")
    public ResponseEntity<?> rolledBack(@PathVariable String version, @RequestBody(required = false) Map<String, String> request, Authentication a) {
        return ok(releaseService.rolledBack(version, request == null ? null : request.get("reason"), ctx(a)));
    }

    @Operation(summary = "Publish release notes to the institutions")
    @Permission(name = "Publish Release Notes", code = "PUBLISH_RELEASE_NOTES")
    @PostMapping("/releases/{version}/publish-notes")
    public ResponseEntity<?> publish(@PathVariable String version, Authentication a) {
        return ok(releaseService.publishNotes(version, ctx(a)));
    }

    // ---------------------------------------------------------------- trust documents (BP-77 step 6)

    @Operation(summary = "Add a trust document", description = "Certificate, report, pen-test summary, sub-processor list or policy (upload the file first)")
    @Permission(name = "Add Trust Document", code = "ADD_TRUST_DOCUMENT")
    @PostMapping("/trust-documents")
    public ResponseEntity<?> addDocument(@RequestBody TrustService.DocumentRequest request, Authentication a) {
        return ok(trustService.add(request, ctx(a)));
    }

    @Operation(summary = "Trust documents")
    @Permission(name = "View Trust Documents", code = "VIEW_TRUST_DOCUMENTS")
    @GetMapping("/trust-documents")
    public ResponseEntity<?> documents(Authentication a) {
        return ok(trustService.all(ctx(a)));
    }

    @Operation(summary = "Publish or withdraw a trust document")
    @Permission(name = "Publish Trust Document", code = "PUBLISH_TRUST_DOCUMENT")
    @PostMapping("/trust-documents/{id}/published")
    public ResponseEntity<?> publishDocument(@PathVariable UUID id, @RequestParam boolean value, Authentication a) {
        return ok(trustService.publish(id, value, ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
