package tz.com.microfinace.reporting.controllers;

import tz.com.microfinace.auth.services.RequiresStepUp;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.reporting.services.ReportExports;
import tz.com.microfinace.reporting.services.ReportingService;

import java.time.LocalDate;
import java.util.UUID;

/** Management dashboard and CSV exports (FR-REP, KPI set 15.5). */
@Tag(name = "Report Controller", description = "Dashboard KPIs (portfolio, PAR, collections, origination, savings) and CSV exports")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/reports")
public class ReportController {
    private final ReportingService reportingService;
    private final ReportExports reportExports;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Dashboard", description = "KPIs for a period (default: this month to date), for the institution or one branch")
    @Permission(name = "View Management Dashboard", code = "VIEW_MANAGEMENT_DASHBOARD")
    @GetMapping("/dashboard")
    public ResponseEntity<?> dashboard(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                       @RequestParam(required = false) UUID branchId, Authentication authentication) {
        return apiResponseUtil.getResponse(reportingService.dashboard(from, to, branchId, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Export", description = "CSV of loan-portfolio, disbursements, collections or savings-balances")
    @RequiresStepUp
    @Permission(name = "Export Reports", code = "EXPORT_REPORTS")
    @GetMapping(value = "/{name}/export", produces = "text/csv")
    public ResponseEntity<String> export(@PathVariable String name,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                         @RequestParam(required = false) UUID branchId, Authentication authentication) {
        String csv = reportExports.export(name, from, to, branchId, ctx(authentication));
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + ".csv\"")
                .contentType(new MediaType("text", "csv")).body(csv);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
