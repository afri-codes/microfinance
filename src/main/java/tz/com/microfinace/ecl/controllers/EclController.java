package tz.com.microfinace.ecl.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.ecl.dto.EclDtos;
import tz.com.microfinace.ecl.services.EclService;

import java.util.UUID;

/** IFRS 9 expected credit loss (BP-54, API /ecl, W-63): settings, runs, overlays, approval, loan flags, back-test. */
@Tag(name = "ECL Controller", description = "IFRS 9 staging and ECL runs; overlays with reason and expiry; approval posts to the IFRS book")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/ecl")
public class EclController {
    private final EclService eclService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "ECL settings", description = "Staging thresholds, PD/LGD per stage and product, scenarios (BR-33)")
    @Permission(name = "View ECL Settings", code = "VIEW_ECL_SETTINGS")
    @GetMapping("/settings")
    public ResponseEntity<?> settings(Authentication a) {
        return apiResponseUtil.getResponse(eclService.settings(ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update ECL settings", description = "Turning on moves the regulatory provision to the regulatory book")
    @Permission(name = "Update ECL Settings", code = "UPDATE_ECL_SETTINGS")
    @PutMapping("/settings")
    public ResponseEntity<?> updateSettings(@RequestBody EclDtos.Settings request, Authentication a) {
        return apiResponseUtil.getResponse(eclService.updateSettings(request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Run IFRS 9 ECL", description = "Stages and measures every active loan as of a date (default today)")
    @Permission(name = "Run ECL", code = "RUN_ECL")
    @PostMapping("/runs")
    public ResponseEntity<?> run(@RequestBody(required = false) EclDtos.RunRequest request, Authentication a) {
        return apiResponseUtil.getResponse(eclService.run(request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "ECL runs", description = "Latest first")
    @Permission(name = "View ECL Runs", code = "VIEW_ECL_RUNS")
    @GetMapping("/runs")
    public ResponseEntity<?> runs(Authentication a) {
        return apiResponseUtil.getResponse(eclService.runs(ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "ECL run review", description = "Stages, movement, stage migration, scenarios, overlays and the posting per branch")
    @Permission(name = "View ECL Run", code = "VIEW_ECL_RUN")
    @GetMapping("/runs/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(eclService.get(id, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Loan-level results", description = "Stage, PD, LGD, EAD and ECL; filter by stage or branch")
    @Permission(name = "View ECL Results", code = "VIEW_ECL_RESULTS")
    @GetMapping("/runs/{id}/results")
    public ResponseEntity<?> results(@PathVariable UUID id, @RequestParam(required = false) Integer stage, @RequestParam(required = false) UUID branchId,
                                     Pageable pageable, Authentication a) {
        return apiResponseUtil.getResponse(eclService.results(id, stage, branchId, pageable, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Add an overlay", description = "Amount for a branch, product or stage; reason and expiry required")
    @Permission(name = "Add ECL Overlay", code = "ADD_ECL_OVERLAY")
    @PostMapping("/runs/{id}/overlays")
    public ResponseEntity<?> addOverlay(@PathVariable UUID id, @RequestBody EclDtos.OverlayRequest request, Authentication a) {
        return apiResponseUtil.getResponse(eclService.addOverlay(id, request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Remove an overlay", description = "Before the run is approved")
    @Permission(name = "Remove ECL Overlay", code = "REMOVE_ECL_OVERLAY")
    @DeleteMapping("/runs/{id}/overlays/{overlayId}")
    public ResponseEntity<?> removeOverlay(@PathVariable UUID id, @PathVariable UUID overlayId, Authentication a) {
        return apiResponseUtil.getResponse(eclService.removeOverlay(id, overlayId, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve a run", description = "By a finance manager who neither ran it nor entered its overlays; posts to the IFRS book")
    @Permission(name = "Approve ECL Run", code = "APPROVE_ECL_RUN")
    @PostMapping("/runs/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable UUID id, @RequestBody(required = false) EclDtos.CommentRequest request, Authentication a) {
        return apiResponseUtil.getResponse(eclService.approve(id, request == null ? null : request.comment(), ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject a run")
    @Permission(name = "Reject ECL Run", code = "REJECT_ECL_RUN")
    @PostMapping("/runs/{id}/reject")
    public ResponseEntity<?> reject(@PathVariable UUID id, @RequestBody EclDtos.CommentRequest request, Authentication a) {
        return apiResponseUtil.getResponse(eclService.reject(id, request.comment(), ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Back-test", description = "Defaults observed by a later approved run against the 12-month PD of the base run (BP-62)")
    @Permission(name = "Back-test ECL", code = "BACKTEST_ECL")
    @GetMapping("/backtest")
    public ResponseEntity<?> backtest(@RequestParam UUID baseRunId, @RequestParam(required = false) UUID compareRunId, Authentication a) {
        return apiResponseUtil.getResponse(eclService.backtest(baseRunId, compareRunId, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Loan credit-risk flags", description = "Active watch-list, restructured and legal flags")
    @Permission(name = "View ECL Loan Flags", code = "VIEW_ECL_LOAN_FLAGS")
    @GetMapping("/loan-flags")
    public ResponseEntity<?> flags(Authentication a) {
        return apiResponseUtil.getResponse(eclService.flags(ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Flag a loan", description = "WATCH_LIST or RESTRUCTURED: stage 2; LEGAL: stage 3")
    @Permission(name = "Flag Loan For ECL", code = "FLAG_LOAN_ECL")
    @PostMapping("/loan-flags")
    public ResponseEntity<?> flag(@RequestBody EclDtos.FlagRequest request, Authentication a) {
        return apiResponseUtil.getResponse(eclService.flag(request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Clear a loan flag", description = "With a reason")
    @Permission(name = "Clear ECL Loan Flag", code = "CLEAR_ECL_LOAN_FLAG")
    @PostMapping("/loan-flags/{id}/clear")
    public ResponseEntity<?> clear(@PathVariable UUID id, @RequestBody EclDtos.CommentRequest request, Authentication a) {
        return apiResponseUtil.getResponse(eclService.clearFlag(id, request.comment(), ctx(a)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
