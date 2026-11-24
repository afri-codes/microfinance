package tz.com.microfinace.riskScoring.controllers;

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
import tz.com.microfinace.loans.services.LoanApplicationService;
import tz.com.microfinace.riskScoring.services.ScoringService;

import java.time.LocalDate;
import java.util.UUID;

/** Credit scoring (BP-18, BP-63; API /loan-applications/{id}/assessments): score, reasons, reviews, scorecards and KPIs. */
@Tag(name = "Scoring Controller", description = "Scores with reason codes, explanations in the customer's language, human reviews, scorecard versions")
@RestController
@RequiredArgsConstructor
public class ScoringController {
    private final ScoringService scoringService;
    private final LoanApplicationService applicationService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Score an application again", description = "With the approved scorecard; the status does not change")
    @Permission(name = "Run Loan Assessment", code = "RUN_LOAN_ASSESSMENT")
    @PostMapping("/api/loan-applications/{id}/assessments")
    public ResponseEntity<?> rescore(@PathVariable UUID id, Authentication a) {
        return ok(applicationService.rescore(id, ctx(a)));
    }

    @Operation(summary = "Latest assessment", description = "Score, band, points per characteristic, reason codes, inputs and the decision rule")
    @Permission(name = "View Loan Assessment", code = "VIEW_LOAN_ASSESSMENT")
    @GetMapping("/api/loan-applications/{id}/assessment")
    public ResponseEntity<?> latest(@PathVariable UUID id, Authentication a) {
        return ok(scoringService.latest(id, ctx(a)));
    }

    @Operation(summary = "All assessments of an application")
    @Permission(name = "View Loan Assessments", code = "VIEW_LOAN_ASSESSMENTS")
    @GetMapping("/api/loan-applications/{id}/assessments")
    public ResponseEntity<?> history(@PathVariable UUID id, Authentication a) {
        return ok(scoringService.history(id, ctx(a)));
    }

    @Operation(summary = "Explanation for the customer", description = "Plain-language reasons in the customer's language (or language=en|sw)")
    @Permission(name = "Explain Loan Assessment", code = "EXPLAIN_LOAN_ASSESSMENT")
    @GetMapping("/api/assessments/{id}/explanation")
    public ResponseEntity<?> explain(@PathVariable UUID id, @RequestParam(required = false) String language, Authentication a) {
        return ok(scoringService.explain(id, language, ctx(a)));
    }

    @Operation(summary = "Customer asks for a human review", description = "Of an automated decline (BP-63)")
    @Permission(name = "Request Scoring Review", code = "REQUEST_SCORING_REVIEW")
    @PostMapping("/api/assessments/{id}/review-requests")
    public ResponseEntity<?> requestReview(@PathVariable UUID id, @RequestBody(required = false) ScoringService.ReviewRequest request, Authentication a) {
        return ok(scoringService.requestReview(id, request, ctx(a)));
    }

    @Operation(summary = "Open human reviews")
    @Permission(name = "View Scoring Reviews", code = "VIEW_SCORING_REVIEWS")
    @GetMapping("/api/scoring/reviews")
    public ResponseEntity<?> reviews(Authentication a) {
        return ok(scoringService.openReviews(ctx(a)));
    }

    @Operation(summary = "Decide a human review", description = "Confirm the decline or override it (back to normal review); by someone other than who took the request")
    @Permission(name = "Decide Scoring Review", code = "DECIDE_SCORING_REVIEW")
    @PostMapping("/api/scoring/reviews/{id}/decision")
    public ResponseEntity<?> decide(@PathVariable UUID id, @RequestBody ScoringService.ReviewDecision request, Authentication a) {
        return ok(scoringService.decideReview(id, request, ctx(a)));
    }

    @Operation(summary = "Scorecard versions", description = "Including the built-in default when none is approved")
    @Permission(name = "View Scorecards", code = "VIEW_SCORECARDS")
    @GetMapping("/api/scoring/scorecards")
    public ResponseEntity<?> scorecards(Authentication a) {
        return ok(scoringService.scorecards(ctx(a)));
    }

    @Operation(summary = "Draft a scorecard version", description = "Characteristics, bins, cut-offs and the automated-decision switches, with the reason")
    @Permission(name = "Draft Scorecard", code = "DRAFT_SCORECARD")
    @PostMapping("/api/scoring/scorecards")
    public ResponseEntity<?> draft(@RequestBody ScoringService.ScorecardDraft request, Authentication a) {
        return ok(scoringService.draft(request, ctx(a)));
    }

    @Operation(summary = "Approve a scorecard version", description = "By someone other than its author; it replaces the current one")
    @Permission(name = "Approve Scorecard", code = "APPROVE_SCORECARD")
    @PostMapping("/api/scoring/scorecards/{version}/approve")
    public ResponseEntity<?> approve(@PathVariable int version, Authentication a) {
        return ok(scoringService.approve(version, ctx(a)));
    }

    @Operation(summary = "Reject a scorecard draft")
    @Permission(name = "Reject Scorecard", code = "REJECT_SCORECARD")
    @PostMapping("/api/scoring/scorecards/{version}/reject")
    public ResponseEntity<?> reject(@PathVariable int version, Authentication a) {
        return ok(scoringService.rejectDraft(version, ctx(a)));
    }

    @Operation(summary = "Scoring KPIs", description = "Decisions, approval and override rates, default rate by band")
    @Permission(name = "View Scoring Metrics", code = "VIEW_SCORING_METRICS")
    @GetMapping("/api/scoring/metrics")
    public ResponseEntity<?> metrics(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, Authentication a) {
        return ok(scoringService.metrics(from, to, ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
