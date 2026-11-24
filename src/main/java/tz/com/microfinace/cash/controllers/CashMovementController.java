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

/** Confirmation of cash movements (dual custody). */
@Tag(name = "Cash Movement Controller", description = "Confirm, receive or reject floats, returns, bank movements and transfers")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/cash-movements")
public class CashMovementController {
    private final CashService cashService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Movements waiting for confirmation or receipt")
    @Permission(name = "View Pending Cash Movements", code = "VIEW_PENDING_CASH_MOVEMENTS")
    @GetMapping("/pending")
    public ResponseEntity<?> getPending(Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.getPendingMovements(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Confirm a movement", description = "Never by the person who started it; balances and ledger change now")
    @Permission(name = "Confirm Cash Movement", code = "CONFIRM_CASH_MOVEMENT")
    @PostMapping("/{id}/confirm")
    public ResponseEntity<?> confirm(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.confirmMovement(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Receive a transfer", description = "At the receiving branch")
    @Permission(name = "Receive Cash Transfer", code = "RECEIVE_CASH_TRANSFER")
    @PostMapping("/{id}/receive")
    public ResponseEntity<?> receive(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.receiveTransfer(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject a movement")
    @Permission(name = "Reject Cash Movement", code = "REJECT_CASH_MOVEMENT")
    @PostMapping("/{id}/reject")
    public ResponseEntity<?> reject(@PathVariable UUID id, @RequestBody @Valid CommentRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.rejectMovement(id, request.getComment(), ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
