package tz.com.microfinace.socialPerformance.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.selfService.entities.CustomerCredential;
import tz.com.microfinace.selfService.services.CustomerAuthService;
import tz.com.microfinace.socialPerformance.entities.ClimateTag;
import tz.com.microfinace.socialPerformance.services.SocialPerformance;

import java.util.Map;
import java.util.UUID;

/** Social and environmental performance (BP-66): profiles, surveys, climate tags, quarterly reports. */
@Tag(name = "Social Performance Controller", description = "Client social profiles, outcome surveys, green and climate tags, social performance reports")
@RestController
@RequiredArgsConstructor
public class SocialPerformanceController {
    private final SocialPerformance service;
    private final CustomerAuthService customerAuth;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Enter the PPI lookup table", description = "Score bands 0-100 and the likelihood below the poverty line, as published for the country")
    @Permission(name = "Set PPI Table", code = "SET_PPI_TABLE")
    @PutMapping("/api/social/ppi-table")
    public ResponseEntity<?> ppi(@RequestBody SocialPerformance.PpiRequest body, Authentication a) {
        return ok(service.setPpiTable(body, ctx(a)));
    }

    @Operation(summary = "Capture a client's social profile", description = "At onboarding or renewal: PPI score, location, first-time borrower, business type")
    @Permission(name = "Capture Social Profile", code = "CAPTURE_SOCIAL_PROFILE")
    @PostMapping("/api/social/profiles")
    public ResponseEntity<?> capture(@RequestBody SocialPerformance.ProfileRequest body, Authentication a) {
        return ok(service.capture(body, ctx(a)));
    }

    @Operation(summary = "A client's social profiles")
    @Permission(name = "View Social Profiles", code = "VIEW_SOCIAL_PROFILES")
    @GetMapping("/api/social/profiles/{customerId}")
    public ResponseEntity<?> profiles(@PathVariable UUID customerId, Authentication a) {
        return ok(service.profiles(customerId, ctx(a)));
    }

    @Operation(summary = "Record an outcome survey", description = "Answers taken by an officer (FIELD, BRANCH) or over the phone")
    @Permission(name = "Record Outcome Survey", code = "RECORD_OUTCOME_SURVEY")
    @PostMapping("/api/social/surveys")
    public ResponseEntity<?> survey(@RequestBody SocialPerformance.SurveyRequest body, Authentication a) {
        return ok(service.survey(body, ctx(a)));
    }

    @Operation(summary = "Invite clients to a survey", description = "SMS to the customers named or those whose loan closed in the last days")
    @Permission(name = "Invite Outcome Survey", code = "INVITE_OUTCOME_SURVEY")
    @PostMapping("/api/social/surveys/invitations")
    public ResponseEntity<?> invite(@RequestBody SocialPerformance.InviteRequest body, Authentication a) {
        return ok(service.invite(body, ctx(a)));
    }

    @Operation(summary = "My survey answers (customer)", description = "Business growth, assets, satisfaction 1-5")
    @Permission(name = "Customer Survey", code = "CUSTOMER_SURVEY", exempted = true)
    @PostMapping("/api/customer/v1/me/survey")
    public ResponseEntity<?> mySurvey(@RequestBody SocialPerformance.SurveyRequest body, Authentication a) {
        CustomerCredential c = customerAuth.credentialOf(ctx(a).userId());
        return ok(service.selfSurvey(c.getTenantId(), c.getCustomerId(), body, "APP"));
    }

    @Operation(summary = "Tag a product", description = "Green and climate exposure; its loans follow unless tagged themselves")
    @Permission(name = "Tag Product Climate", code = "TAG_PRODUCT_CLIMATE")
    @PutMapping("/api/social/climate/products/{id}")
    public ResponseEntity<?> tagProduct(@PathVariable UUID id, @RequestBody SocialPerformance.TagRequest body, Authentication a) {
        return ok(service.tag(ClimateTag.SubjectType.PRODUCT, id, body, ctx(a)));
    }

    @Operation(summary = "Tag a loan by hand", description = "Wins over the tagging run")
    @Permission(name = "Tag Loan Climate", code = "TAG_LOAN_CLIMATE")
    @PutMapping("/api/social/climate/loans/{id}")
    public ResponseEntity<?> tagLoan(@PathVariable UUID id, @RequestBody SocialPerformance.TagRequest body, Authentication a) {
        return ok(service.tag(ClimateTag.SubjectType.LOAN, id, body, ctx(a)));
    }

    @Operation(summary = "Climate rules and product tags")
    @Permission(name = "View Climate Setup", code = "VIEW_CLIMATE_SETUP")
    @GetMapping("/api/social/climate")
    public ResponseEntity<?> climate(Authentication a) {
        return ok(service.climateSetup(ctx(a)));
    }

    @Operation(summary = "Add a climate rule", description = "SECTOR keyword or REGION name: green, exposure, reason")
    @Permission(name = "Add Climate Rule", code = "ADD_CLIMATE_RULE")
    @PostMapping("/api/social/climate/rules")
    public ResponseEntity<?> addRule(@RequestBody SocialPerformance.RuleRequest body, Authentication a) {
        return ok(service.addRule(body, ctx(a)));
    }

    @Operation(summary = "End a climate rule")
    @Permission(name = "End Climate Rule", code = "END_CLIMATE_RULE")
    @PostMapping("/api/social/climate/rules/{id}/end")
    public ResponseEntity<?> endRule(@PathVariable UUID id, Authentication a) {
        return ok(service.endRule(id, ctx(a)));
    }

    @Operation(summary = "Tag the active loans now", description = "Normally done when a report is prepared")
    @Permission(name = "Run Climate Tagging", code = "RUN_CLIMATE_TAGGING")
    @PostMapping("/api/social/climate/run")
    public ResponseEntity<?> run(Authentication a) {
        return ok(service.runTagging(ctx(a)));
    }

    @Operation(summary = "Social performance reports")
    @Permission(name = "View Social Reports", code = "VIEW_SOCIAL_REPORTS")
    @GetMapping("/api/social/reports")
    public ResponseEntity<?> reports(Authentication a) {
        return ok(service.reports(ctx(a)));
    }

    @Operation(summary = "Prepare the quarter's report", description = "Outreach, outcomes, portfolio quality, climate, client protection")
    @Permission(name = "Prepare Social Report", code = "PREPARE_SOCIAL_REPORT")
    @PostMapping("/api/social/reports")
    public ResponseEntity<?> prepare(@RequestBody(required = false) Map<String, String> body, Authentication a) {
        return ok(service.report(body == null ? null : body.get("period"), ctx(a)));
    }

    @Operation(summary = "A report")
    @Permission(name = "View Social Report", code = "VIEW_SOCIAL_REPORT")
    @GetMapping("/api/social/reports/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(service.get(id, ctx(a)));
    }

    @Operation(summary = "Board review", description = "With the minute; not by who prepared it")
    @Permission(name = "Record Board Review Of Social Report", code = "BOARD_REVIEW_SOCIAL_REPORT")
    @PostMapping("/api/social/reports/{id}/board-review")
    public ResponseEntity<?> board(@PathVariable UUID id, @RequestBody Map<String, String> body, Authentication a) {
        return ok(service.boardReview(id, body == null ? null : body.get("minute"), body == null ? null : body.get("comment"), ctx(a)));
    }

    @Operation(summary = "Export a report", description = "CSV with the institution's framework codes (default), XML or PDF")
    @Permission(name = "Export Social Report", code = "EXPORT_SOCIAL_REPORT")
    @GetMapping("/api/social/reports/{id}/export")
    public ResponseEntity<byte[]> export(@PathVariable UUID id, @RequestParam(required = false) String format, Authentication a) {
        SocialPerformance.Export e = service.export(id, format, ctx(a));
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + e.fileName() + "\"")
                .contentType(MediaType.parseMediaType(e.contentType())).body(e.content());
    }

    @Operation(summary = "Social reporting settings")
    @Permission(name = "View Social Settings", code = "VIEW_SOCIAL_SETTINGS")
    @GetMapping("/api/social/settings")
    public ResponseEntity<?> settings(Authentication a) {
        return ok(service.settings(ctx(a).tenantId()));
    }

    @Operation(summary = "Change social reporting settings", description = "Youth age limit; framework codes per metric (SPI, IRIS+)")
    @Permission(name = "Change Social Settings", code = "CHANGE_SOCIAL_SETTINGS")
    @PutMapping("/api/social/settings")
    public ResponseEntity<?> updateSettings(@RequestBody SocialPerformance.SettingsRequest body, Authentication a) {
        return ok(service.updateSettings(body, ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
