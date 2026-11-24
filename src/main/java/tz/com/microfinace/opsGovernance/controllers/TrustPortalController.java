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
import tz.com.microfinace.opsGovernance.services.IncidentService;
import tz.com.microfinace.opsGovernance.services.ReleaseService;
import tz.com.microfinace.opsGovernance.services.TrustService;

import java.util.Map;
import java.util.UUID;

/** What institutions see (BP-74 steps 3-4, BP-77 step 6, BP-78 step 6): incident notices and reports, trust portal, release notes, status. */
@Tag(name = "Trust Portal Controller", description = "Incident notices and regulatory reports, trust documents, uptime, release notes, status page")
@RestController
@RequiredArgsConstructor
public class TrustPortalController {
    private final IncidentService incidentService;
    private final TrustService trustService;
    private final ReleaseService releaseService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Platform status", description = "Each service OPERATIONAL, DEGRADED or OUTAGE, with public incident messages")
    @Permission(name = "View Platform Status", code = "VIEW_PLATFORM_STATUS", exempted = true)
    @GetMapping("/api/status")
    public ResponseEntity<?> status() {
        return ok(trustService.status());
    }

    @Operation(summary = "Incident notices", description = "Major incidents that affected the institution")
    @Permission(name = "View Incident Notices", code = "VIEW_INCIDENT_NOTICES")
    @GetMapping("/api/incident-notices")
    public ResponseEntity<?> notices(Authentication a) {
        return ok(incidentService.notices(ctx(a)));
    }

    @Operation(summary = "Regulatory incident reports", description = "Drafted for the institution to submit to its regulator, with deadlines")
    @Permission(name = "View Incident Reports", code = "VIEW_INCIDENT_REPORTS")
    @GetMapping("/api/incident-reports")
    public ResponseEntity<?> reports(Authentication a) {
        return ok(incidentService.tenantReports(ctx(a)));
    }

    @Operation(summary = "Record a report as submitted", description = "With the regulator's reference")
    @Permission(name = "Submit Incident Report", code = "SUBMIT_INCIDENT_REPORT")
    @PostMapping("/api/incident-reports/{id}/submitted")
    public ResponseEntity<?> submitted(@PathVariable UUID id, @RequestBody(required = false) Map<String, String> request, Authentication a) {
        return ok(incidentService.submitted(id, request == null ? null : request.get("regulatorReference"), ctx(a)));
    }

    @Operation(summary = "Trust portal", description = "Certificates, reports, sub-processors, tier 1 uptime and control coverage")
    @Permission(name = "View Trust Portal", code = "VIEW_TRUST_PORTAL")
    @GetMapping("/api/trust")
    public ResponseEntity<?> portal() {
        return ok(trustService.portal());
    }

    @Operation(summary = "Download a trust document")
    @Permission(name = "Download Trust Document", code = "DOWNLOAD_TRUST_DOCUMENT")
    @GetMapping("/api/trust/documents/{id}")
    public ResponseEntity<?> download(@PathVariable UUID id) {
        return ok(trustService.download(id));
    }

    @Operation(summary = "Release notes", description = "Published notes and API deprecations")
    @Permission(name = "View Release Notes", code = "VIEW_RELEASE_NOTES")
    @GetMapping("/api/release-notes")
    public ResponseEntity<?> notes() {
        return ok(releaseService.notes());
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
