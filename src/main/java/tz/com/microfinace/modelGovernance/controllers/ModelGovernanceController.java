package tz.com.microfinace.modelGovernance.controllers;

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
import tz.com.microfinace.modelGovernance.services.ModelGovernanceService;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/** Model registry and lifecycle (BP-62, FR-CMP-06; API /models): cards, versions, validation, committee, deployment, monitoring, rollback. */
@Tag(name = "Model Governance Controller", description = "Register, validate, approve, deploy, monitor, roll back and retire models")
@RestController
@RequiredArgsConstructor
public class ModelGovernanceController {
    private final ModelGovernanceService service;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Model registry", description = "Each model's card, versions with their validation and last monitoring, and what scores")
    @Permission(name = "View Models", code = "VIEW_MODELS")
    @GetMapping("/api/models")
    public ResponseEntity<?> models(Authentication a) {
        return ok(service.models(ctx(a)));
    }

    @Operation(summary = "Register a model", description = "The model card: purpose, risk tier, data sources, features, intended population, owner")
    @Permission(name = "Manage Models", code = "MANAGE_MODELS")
    @PostMapping("/api/models")
    public ResponseEntity<?> register(@RequestBody ModelGovernanceService.ModelCard body, Authentication a) {
        return ok(service.register(body, ctx(a)));
    }

    @Operation(summary = "A model")
    @Permission(name = "View Model", code = "VIEW_MODEL")
    @GetMapping("/api/models/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(service.get(id, ctx(a)));
    }

    @Operation(summary = "Change monitoring thresholds", description = "PSI, Gini and fairness floors, sample, shadow days, automatic rollback (BR-39); not by the owner")
    @Permission(name = "Set Model Thresholds", code = "SET_MODEL_THRESHOLDS")
    @PutMapping("/api/models/{id}/thresholds")
    public ResponseEntity<?> thresholds(@PathVariable UUID id, @RequestBody ModelGovernanceService.Thresholds body, Authentication a) {
        return ok(service.setThresholds(id, body, ctx(a)));
    }

    @Operation(summary = "Versions of a model")
    @Permission(name = "View Model Versions", code = "VIEW_MODEL_VERSIONS")
    @GetMapping("/api/models/{id}/versions")
    public ResponseEntity<?> versions(@PathVariable UUID id, Authentication a) {
        return ok(service.get(id, ctx(a)).versions());
    }

    @Operation(summary = "Add a version", description = "A scorecard version (by number), or another model's artefact URI, with the change and the data lineage")
    @Permission(name = "Add Model Version", code = "ADD_MODEL_VERSION")
    @PostMapping("/api/models/{id}/versions")
    public ResponseEntity<?> addVersion(@PathVariable UUID id, @RequestBody ModelGovernanceService.VersionRequest body, Authentication a) {
        return ok(service.addVersion(id, body, ctx(a)));
    }

    @Operation(summary = "A version", description = "With its validation report and last monitoring result")
    @Permission(name = "View Model Version", code = "VIEW_MODEL_VERSION")
    @GetMapping("/api/models/{id}/versions/{v}")
    public ResponseEntity<?> version(@PathVariable UUID id, @PathVariable int v, Authentication a) {
        return ok(service.version(id, v, ctx(a)));
    }

    @Operation(summary = "Back-test a scorecard version", description = "Re-scores the last 24 months of applications: AUC/Gini, stability, bad rate by band, fairness")
    @Permission(name = "Back-test Model Version", code = "BACKTEST_MODEL_VERSION")
    @GetMapping("/api/models/{id}/versions/{v}/backtest")
    public ResponseEntity<?> backtest(@PathVariable UUID id, @PathVariable int v, Authentication a) {
        return ok(service.backtest(id, v, ctx(a)));
    }

    @Operation(summary = "Validation report", description = "By an independent validator (not the owner or developer); a HIGH finding fails it")
    @Permission(name = "Validate Model", code = "VALIDATE_MODEL")
    @PostMapping("/api/models/{id}/versions/{v}/validation")
    public ResponseEntity<?> validate(@PathVariable UUID id, @PathVariable int v, @RequestBody ModelGovernanceService.ValidationRequest body, Authentication a) {
        return ok(service.validate(id, v, body, ctx(a)));
    }

    @Operation(summary = "Committee decision", description = "APPROVE, APPROVE_WITH_CONDITIONS or REJECT, by someone other than owner, developer and validator (MODEL_APPROVED)")
    @Permission(name = "Approve Model", code = "APPROVE_MODEL")
    @PostMapping("/api/models/{id}/versions/{v}/approve")
    public ResponseEntity<?> approve(@PathVariable UUID id, @PathVariable int v, @RequestBody ModelGovernanceService.DecisionRequest body, Authentication a) {
        return ok(service.decide(id, v, body, ctx(a)));
    }

    @Operation(summary = "Deploy a version", description = "SHADOW or CHALLENGER (scored alongside, not deciding) or CHAMPION (decides); only approved versions")
    @Permission(name = "Deploy Model", code = "DEPLOY_MODEL")
    @PostMapping("/api/models/{id}/versions/{v}/deploy")
    public ResponseEntity<?> deploy(@PathVariable UUID id, @PathVariable int v, @RequestBody ModelGovernanceService.DeployRequest body, Authentication a) {
        return ok(service.deploy(id, v, body, ctx(a)));
    }

    @Operation(summary = "Retire a version", description = "Not the champion; its artefact, report and decisions are kept")
    @Permission(name = "Retire Model Version", code = "RETIRE_MODEL_VERSION")
    @PostMapping("/api/models/{id}/versions/{v}/retire")
    public ResponseEntity<?> retireVersion(@PathVariable UUID id, @PathVariable int v, @RequestBody Map<String, String> body, Authentication a) {
        return ok(service.retireVersion(id, v, body == null ? null : body.get("reason"), ctx(a)));
    }

    @Operation(summary = "Report monitoring figures", description = "For a model the system cannot measure itself; judged against its thresholds")
    @Permission(name = "Report Model Metrics", code = "REPORT_MODEL_METRICS")
    @PostMapping("/api/models/{id}/versions/{v}/metrics")
    public ResponseEntity<?> report(@PathVariable UUID id, @PathVariable int v, @RequestBody ModelGovernanceService.MetricReport body, Authentication a) {
        return ok(service.report(id, v, body, ctx(a)));
    }

    @Operation(summary = "Roll back the champion", description = "To the last approved version, or rule-based scoring (MODEL_ROLLED_BACK); a task for the owner")
    @Permission(name = "Roll Back Model", code = "ROLL_BACK_MODEL")
    @PostMapping("/api/models/{id}/rollback")
    public ResponseEntity<?> rollback(@PathVariable UUID id, @RequestBody Map<String, String> body, Authentication a) {
        return ok(service.rollback(id, body == null ? null : body.get("reason"), ctx(a)));
    }

    @Operation(summary = "Withdraw a model", description = "Status RETIRED; a scorecard falls back to rule-based scoring")
    @Permission(name = "Retire Model", code = "RETIRE_MODEL")
    @PostMapping("/api/models/{id}/retire")
    public ResponseEntity<?> retire(@PathVariable UUID id, @RequestBody Map<String, String> body, Authentication a) {
        return ok(service.retireModel(id, body == null ? null : body.get("reason"), ctx(a)));
    }

    @Operation(summary = "Measure now", description = "Stability, performance and fairness of every deployed version today; a breach acts as overnight")
    @Permission(name = "Monitor Model", code = "MONITOR_MODEL")
    @PostMapping("/api/models/{id}/monitor")
    public ResponseEntity<?> monitor(@PathVariable UUID id, Authentication a) {
        return ok(service.monitorNow(id, ctx(a)));
    }

    @Operation(summary = "Monitoring history", description = "Default the last 90 days")
    @Permission(name = "View Model Metrics", code = "VIEW_MODEL_METRICS")
    @GetMapping("/api/models/{id}/metrics")
    public ResponseEntity<?> metrics(@PathVariable UUID id, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, Authentication a) {
        return ok(service.metrics(id, from, to, ctx(a)));
    }

    @Operation(summary = "Open model owner tasks", description = "After rollbacks, breaches and drift warnings")
    @Permission(name = "View Model Tasks", code = "VIEW_MODEL_TASKS")
    @GetMapping("/api/model-tasks")
    public ResponseEntity<?> tasks(Authentication a) {
        return ok(service.openTasks(ctx(a)));
    }

    @Operation(summary = "Close a model task", description = "With what was done")
    @Permission(name = "Close Model Task", code = "CLOSE_MODEL_TASK")
    @PostMapping("/api/model-tasks/{id}/close")
    public ResponseEntity<?> closeTask(@PathVariable UUID id, @RequestBody ModelGovernanceService.TaskClose body, Authentication a) {
        return ok(service.closeTask(id, body, ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
