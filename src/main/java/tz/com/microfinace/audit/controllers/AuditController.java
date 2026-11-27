package tz.com.microfinace.audit.controllers;

import tz.com.microfinace.auth.services.RequiresStepUp;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.audit.services.AuditService;
import tz.com.microfinace.auth.services.AuthContext;

import java.time.LocalDate;
import java.util.UUID;

/** Audit trail search, entity timelines and tamper check (BP-41, API audit.read). */
@Tag(name = "Audit Controller", description = "Immutable, hash-chained audit records: search, timeline export, chain verification")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/audit")
public class AuditController {
    private final AuditService auditService;
    private final tz.com.microfinace.audit.services.DailyReviewService dailyReviewService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Search", description = "By entity, actor, action, operation (permission code) and date; newest first")
    @Permission(name = "Read Audit Records", code = "READ_AUDIT_RECORDS")
    @GetMapping("/records")
    public ResponseEntity<?> search(@RequestParam(required = false) String entityType, @RequestParam(required = false) String entityId,
                                    @RequestParam(required = false) UUID actorId, @RequestParam(required = false) String action,
                                    @RequestParam(required = false) String operation,
                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                    @RequestParam(required = false) UUID tenantId, @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "50") int size, Authentication authentication) {
        var filter = new AuditService.Filter(entityType, entityId, actorId, action, operation, from, to);
        return apiResponseUtil.getResponse(auditService.search(filter, tenantId, ctx(authentication), PageRequest.of(page, Math.min(size, 500))),
                ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Timeline export", description = "Every record of one entity, oldest first, as CSV; the export is audited")
    @RequiresStepUp
    @Permission(name = "Export Audit Timeline", code = "EXPORT_AUDIT_TIMELINE")
    @GetMapping(value = "/timeline/export", produces = "text/csv")
    public ResponseEntity<String> timeline(@RequestParam String entityType, @RequestParam String entityId,
                                           @RequestParam(required = false) UUID tenantId, Authentication authentication) {
        String csv = auditService.timelineCsv(entityType, entityId, tenantId, ctx(authentication));
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"audit-" + entityType + "-" + entityId + ".csv\"")
                .contentType(new MediaType("text", "csv")).body(csv);
    }

    @Operation(summary = "Verify chain", description = "Re-computes the hash chain; reports the first record that was changed or removed")
    @Permission(name = "Verify Audit Chain", code = "VERIFY_AUDIT_CHAIN")
    @GetMapping("/verify")
    public ResponseEntity<?> verify(@RequestParam(required = false) UUID tenantId, Authentication authentication) {
        return apiResponseUtil.getResponse(auditService.verify(tenantId, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Daily security review", description = "One day's privileged actions, failed sign-ins, overrides and after-hours activity, and its sign-off (BP-41)")
    @Permission(name = "View Daily Security Review", code = "VIEW_DAILY_SECURITY_REVIEW")
    @GetMapping("/daily-review")
    public ResponseEntity<?> dailyReview(@RequestParam @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate date,
                                         Authentication authentication) {
        return apiResponseUtil.getResponse(dailyReviewService.review(date, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Days not yet reviewed", description = "Within the last N days (default 30)")
    @Permission(name = "View Unreviewed Security Days", code = "VIEW_UNREVIEWED_SECURITY_DAYS")
    @GetMapping("/daily-review/unreviewed")
    public ResponseEntity<?> unreviewed(@RequestParam(defaultValue = "30") int days, Authentication authentication) {
        return apiResponseUtil.getResponse(dailyReviewService.unreviewed(Math.min(days, 366), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Sign off a day's security review", description = "Findings are required when the day had anything to review")
    @Permission(name = "Sign Off Daily Security Review", code = "SIGN_OFF_DAILY_SECURITY_REVIEW")
    @PostMapping("/daily-review/{date}/sign-off")
    public ResponseEntity<?> signOff(@PathVariable @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate date,
                                     @RequestBody(required = false) tz.com.microfinace.audit.services.DailyReviewService.SignOff body, Authentication authentication) {
        return apiResponseUtil.getResponse(dailyReviewService.signOff(date, body, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
