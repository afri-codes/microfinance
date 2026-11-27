package tz.com.microfinace.groups.controllers;

import tz.com.microfinace.auth.services.RequiresStepUp;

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
import tz.com.microfinace.groups.entities.*;
import tz.com.microfinace.groups.services.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Group loan applications (BP-32 loan cycle): submit, batch disbursement. */
@Tag(name = "Group Loan Controller", description = "Group loan applications with member sub-applications and batch disbursement")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/group-loans")
public class GroupLoanController {
    private final GroupLoanService loanService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record PayoutRequest(tz.com.microfinace.loans.entities.Channel channel, String reference) {
    }

    @Operation(summary = "A group loan application", description = "Members, their applications and statuses, those left out and why")
    @Permission(name = "View Group Loan Application", code = "VIEW_GROUP_LOAN_APPLICATION")
    @GetMapping("/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(loanService.get(id, ctx(a)));
    }

    @Operation(summary = "Submit every member's application")
    @Permission(name = "Submit Group Loan", code = "SUBMIT_GROUP_LOAN")
    @PostMapping("/{id}/submit")
    public ResponseEntity<?> submit(@PathVariable UUID id, Authentication a) {
        return ok(loanService.submit(id, ctx(a)));
    }

    @Operation(summary = "Request the batch payout", description = "Every accepted member's loan on one channel")
    @Permission(name = "Request Group Disbursement", code = "REQUEST_GROUP_DISBURSEMENT")
    @PostMapping("/{id}/disbursement")
    public ResponseEntity<?> request(@PathVariable UUID id, @RequestBody PayoutRequest request, Authentication a) {
        return ok(loanService.requestDisbursement(id, request.channel(), request.reference(), ctx(a)));
    }

    @Operation(summary = "Authorise the batch payout", description = "By someone other than who requested it")
    @RequiresStepUp
    @Permission(name = "Authorise Group Disbursement", code = "AUTHORISE_GROUP_DISBURSEMENT")
    @PostMapping("/{id}/disbursement/authorise")
    public ResponseEntity<?> authorise(@PathVariable UUID id, Authentication a) {
        return ok(loanService.authoriseDisbursement(id, ctx(a)));
    }

    public record CancelRequest(String reason) {
    }

    @Operation(summary = "Withdraw the group application", description = "Cancels every member application not yet paid out")
    @Permission(name = "Cancel Group Loan", code = "CANCEL_GROUP_LOAN")
    @PostMapping("/{id}/cancel")
    public ResponseEntity<?> cancel(@PathVariable UUID id, @RequestBody CancelRequest request, Authentication a) {
        return ok(loanService.cancel(id, request.reason(), ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
