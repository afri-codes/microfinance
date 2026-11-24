package tz.com.microfinace.cash.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cash.dto.*;
import tz.com.microfinace.cash.entities.SessionStatus;
import tz.com.microfinace.cash.services.CashService;

import java.util.UUID;

/** A teller's day on a till (BP-33). */
@Tag(name = "Till Session Controller", description = "Float, returns, closing count and approval, surprise counts")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/till-sessions")
public class TillSessionController {
    private final CashService cashService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "List sessions")
    @Permission(name = "View Till Sessions", code = "VIEW_TILL_SESSIONS")
    @GetMapping
    public ResponseEntity<?> getSessions(@RequestParam(required = false) SessionStatus status, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.getSessions(status, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Session with its movements")
    @Permission(name = "View Till Session", code = "VIEW_TILL_SESSION")
    @GetMapping("/{id}")
    public ResponseEntity<?> getSession(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.getSession(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Request float from the vault", description = "Confirmed by the vault custodian")
    @Permission(name = "Request Till Float", code = "REQUEST_TILL_FLOAT")
    @PostMapping("/{id}/float")
    public ResponseEntity<?> requestFloat(@PathVariable UUID id, @RequestBody @Valid AmountRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.requestFloat(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Return cash to the vault", description = "Confirmed by the vault custodian")
    @Permission(name = "Return Till Cash", code = "RETURN_TILL_CASH")
    @PostMapping("/{id}/returns")
    public ResponseEntity<?> returnCash(@PathVariable UUID id, @RequestBody @Valid AmountRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.returnCash(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Closing count", description = "By denomination; then a supervisor approves")
    @Permission(name = "Submit Till Count", code = "SUBMIT_TILL_COUNT")
    @PostMapping("/{id}/count")
    public ResponseEntity<?> submitCount(@PathVariable UUID id, @RequestBody @Valid CountRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.submitCount(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve the count and close", description = "Shortage to the teller, overage to suspense, cash back to the vault")
    @Permission(name = "Approve Till Close", code = "APPROVE_TILL_CLOSE")
    @PostMapping("/{id}/close")
    public ResponseEntity<?> approveClose(@PathVariable UUID id, @RequestBody(required = false) @Valid CommentRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.approveClose(id, request == null ? null : request.getComment(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Send the count back", description = "The teller counts again")
    @Permission(name = "Reject Till Count", code = "REJECT_TILL_COUNT")
    @PostMapping("/{id}/recount")
    public ResponseEntity<?> rejectCount(@PathVariable UUID id, @RequestBody(required = false) @Valid CommentRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.rejectCount(id, request == null ? null : request.getComment(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Surprise count", description = "By someone other than the teller; recorded with its variance")
    @Permission(name = "Surprise Till Count", code = "SURPRISE_TILL_COUNT")
    @PostMapping("/{id}/surprise-counts")
    public ResponseEntity<?> surpriseCount(@PathVariable UUID id, @RequestBody @Valid CountRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.surpriseCount(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
