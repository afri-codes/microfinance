package tz.com.microfinace.loans.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.loans.dto.*;
import tz.com.microfinace.loans.entities.ApplicationStatus;
import tz.com.microfinace.loans.entities.LoanStatus;
import tz.com.microfinace.loans.services.*;

import java.time.LocalDate;
import java.util.UUID;

/** Lending settings and end-of-day. */
@Tag(name = "Loan Settings Controller", description = "Approval limit, affordability cap, offer validity, channel accounts and end-of-day")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/loan-settings")
public class LoanSettingsController {
    private final LoanSettingsService settingsService;
    private final ApprovalMatrix approvalMatrix;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Lending settings")
    @Permission(name = "View Loan Settings", code = "VIEW_LOAN_SETTINGS")
    @GetMapping
    public ResponseEntity<?> getSettings(Authentication authentication) {
        return apiResponseUtil.getResponse(settingsService.getSettings(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update lending settings")
    @Permission(name = "Update Loan Settings", code = "UPDATE_LOAN_SETTINGS")
    @PutMapping
    public ResponseEntity<?> updateSettings(@RequestBody @Valid LoanSettingsDto request, Authentication authentication) {
        return apiResponseUtil.getResponse(settingsService.updateSettings(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Run loans end-of-day", description = "Interest due, penalties and days past due for a completed date (default yesterday); safe to repeat")
    @Permission(name = "Run Loans End Of Day", code = "RUN_LOANS_END_OF_DAY")
    @PostMapping("/end-of-day")
    public ResponseEntity<?> runEndOfDay(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, Authentication authentication) {
        return apiResponseUtil.getResponse(settingsService.runEndOfDay(date, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approval matrix", description = "Amount bands with the level that decides and the hours it has (BP-20)")
    @Permission(name = "View Approval Matrix", code = "VIEW_APPROVAL_MATRIX")
    @GetMapping("/approval-bands")
    public ResponseEntity<?> bands(Authentication authentication) {
        return apiResponseUtil.getResponse(approvalMatrix.bands(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Replace the approval matrix", description = "Bands from 0 without gaps, the top one open-ended; levels SINGLE, BRANCH_CREDIT, REGIONAL_CREDIT, "
            + "HEAD_OFFICE_CREDIT, BOARD_CREDIT; an empty list goes back to the single-approver limit. Insider loans always go to the board")
    @Permission(name = "Update Approval Matrix", code = "UPDATE_APPROVAL_MATRIX")
    @PutMapping("/approval-bands")
    public ResponseEntity<?> replaceBands(@RequestBody java.util.List<ApprovalMatrix.BandRequest> body, Authentication authentication) {
        return apiResponseUtil.getResponse(approvalMatrix.replace(body, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approval queue", description = "Recommended applications waiting for a decision, overdue first")
    @Permission(name = "View Approval Queue", code = "VIEW_APPROVAL_QUEUE")
    @GetMapping("/approval-queue")
    public ResponseEntity<?> queue(Authentication authentication) {
        return apiResponseUtil.getResponse(approvalMatrix.queue(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
