package tz.com.microfinace.loans.controllers;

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
import tz.com.microfinace.loans.services.ResponsibleLendingService;

import java.time.LocalDate;
import java.util.UUID;

/** Responsible lending (BP-64, FR-LON-03): debt-burden limits, the check of an application, bureau enquiries and stop figures. */
@Tag(name = "Responsible Lending Controller", description = "Over-indebtedness limits and checks across lenders, credit bureau enquiries, client protection figures")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/responsible-lending")
public class ResponsibleLendingController {
    private final ResponsibleLendingService service;
    private final tz.com.microfinace.integration.services.BureauReporting bureauReporting;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Debt-burden limits", description = "Debt service to income, concurrent lenders, bureau policy (BR-41)")
    @Permission(name = "View Debt Burden Limits", code = "VIEW_DEBT_BURDEN_LIMITS")
    @GetMapping("/settings")
    public ResponseEntity<?> settings(Authentication a) {
        return apiResponseUtil.getResponse(service.settings(ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update debt-burden limits")
    @Permission(name = "Update Debt Burden Limits", code = "UPDATE_DEBT_BURDEN_LIMITS")
    @PutMapping("/settings")
    public ResponseEntity<?> update(@RequestBody ResponsibleLendingService.SettingsDto request, Authentication a) {
        return apiResponseUtil.getResponse(service.update(request, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Debt burden of an application", description = "refresh=true asks the credit bureau when no recent report is on file")
    @Permission(name = "Check Debt Burden", code = "CHECK_DEBT_BURDEN")
    @GetMapping("/applications/{id}/debt-burden")
    public ResponseEntity<?> assess(@PathVariable UUID id, @RequestParam(defaultValue = "false") boolean refresh, Authentication a) {
        return apiResponseUtil.getResponse(service.assess(id, refresh, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Recorded debt-burden checks of an application", description = "At submission and approval")
    @Permission(name = "View Debt Checks", code = "VIEW_DEBT_CHECKS")
    @GetMapping("/applications/{id}/checks")
    public ResponseEntity<?> checks(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(service.checksOf(id, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Credit bureau enquiries of a customer", description = "Latest first, with why any failed")
    @Permission(name = "View Bureau Enquiries", code = "VIEW_BUREAU_ENQUIRIES")
    @GetMapping("/customers/{id}/bureau-enquiries")
    public ResponseEntity<?> enquiries(@PathVariable UUID id, Authentication a) {
        return apiResponseUtil.getResponse(service.enquiries(id, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Over-indebtedness stops", description = "Checks, stops and their reasons in a period (client protection, BP-66)")
    @Permission(name = "View Responsible Lending Metrics", code = "VIEW_RESPONSIBLE_LENDING_METRICS")
    @GetMapping("/metrics")
    public ResponseEntity<?> metrics(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, Authentication a) {
        return apiResponseUtil.getResponse(service.metrics(from, to, ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Credit bureau submissions", description = "Monthly data sent to the bureau: records, accepted, rejected, reference (BP-26)")
    @Permission(name = "View Bureau Submissions", code = "VIEW_BUREAU_SUBMISSIONS")
    @GetMapping("/bureau-submissions")
    public ResponseEntity<?> bureauSubmissions(Authentication a) {
        return apiResponseUtil.getResponse(bureauReporting.submissions(ctx(a)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Send a month to the credit bureau", description = "Loans running at the month's end, written off or closed during it; a month can be sent again")
    @Permission(name = "Submit Bureau Data", code = "SUBMIT_BUREAU_DATA")
    @PostMapping("/bureau-submissions/{period}")
    public ResponseEntity<?> submitBureau(@PathVariable String period, Authentication a) {
        return apiResponseUtil.getResponse(bureauReporting.run(period, ctx(a)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
