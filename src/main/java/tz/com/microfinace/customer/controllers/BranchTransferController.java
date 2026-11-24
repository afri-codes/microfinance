package tz.com.microfinace.customer.controllers;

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
import tz.com.microfinace.customer.services.BranchTransferService;

import java.util.UUID;

/** Moving a customer and their accounts to another branch (BP-11). */
@Tag(name = "Branch Transfer Controller", description = "Customer branch transfers: request, approval by a second person, ledger balances moved")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/branch-transfers")
public class BranchTransferController {
    private final BranchTransferService service;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record Decision(Boolean approve, String comment) {
    }

    @Operation(summary = "Branch transfers")
    @Permission(name = "View Branch Transfers", code = "VIEW_BRANCH_TRANSFERS")
    @GetMapping
    public ResponseEntity<?> transfers(Authentication a) {
        return ok(service.transfers(ctx(a)));
    }

    @Operation(summary = "Ask to move a customer", description = "New branch, optional new relationship officer, reason")
    @Permission(name = "Request Branch Transfer", code = "REQUEST_BRANCH_TRANSFER")
    @PostMapping
    public ResponseEntity<?> request(@RequestBody BranchTransferService.TransferRequest body, Authentication a) {
        return ok(service.request(body, ctx(a)));
    }

    @Operation(summary = "Approve or reject a transfer", description = "By someone other than who asked; approval moves the accounts and the ledger balances")
    @Permission(name = "Approve Branch Transfer", code = "APPROVE_BRANCH_TRANSFER")
    @PostMapping("/{id}/decision")
    public ResponseEntity<?> decide(@PathVariable UUID id, @RequestBody Decision body, Authentication a) {
        return ok(service.decide(id, Boolean.TRUE.equals(body.approve()), body.comment(), ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
