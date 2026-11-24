package tz.com.microfinace.savings.controllers;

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
import tz.com.microfinace.savings.services.UnclaimedBalances;

import java.util.UUID;

/** Unclaimed balances (BP-16). */
@Tag(name = "Unclaimed Balances Controller", description = "Dormant balances past the statutory period: run, compliance sign-off, transfer, remittance, restore")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/savings-unclaimed")
public class UnclaimedBalancesController {
    private final UnclaimedBalances service;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record Inclusion(Boolean included, String note) {
    }

    public record Reason(String reason) {
    }

    @Operation(summary = "Unclaimed-balance runs")
    @Permission(name = "View Unclaimed Balances", code = "VIEW_UNCLAIMED_BALANCES")
    @GetMapping("/runs")
    public ResponseEntity<?> runs(Authentication a) {
        return ok(service.runs(ctx(a)));
    }

    @Operation(summary = "A run", description = "Accounts included and excluded, totals per currency")
    @Permission(name = "View Unclaimed Run", code = "VIEW_UNCLAIMED_RUN")
    @GetMapping("/runs/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(service.get(id, ctx(a)));
    }

    @Operation(summary = "Prepare a run", description = "Dormant accounts with no customer activity for the statutory months; the authority they go to")
    @Permission(name = "Prepare Unclaimed Run", code = "PREPARE_UNCLAIMED_RUN")
    @PostMapping("/runs")
    public ResponseEntity<?> prepare(@RequestBody UnclaimedBalances.RunRequest body, Authentication a) {
        return ok(service.prepare(body, ctx(a)));
    }

    @Operation(summary = "Include or leave out an account", description = "Before sign-off; leaving out needs the reason (customer traced)")
    @Permission(name = "Edit Unclaimed Run", code = "EDIT_UNCLAIMED_RUN")
    @PostMapping("/items/{id}/inclusion")
    public ResponseEntity<?> include(@PathVariable UUID id, @RequestBody Inclusion body, Authentication a) {
        return ok(service.setIncluded(id, Boolean.TRUE.equals(body.included()), body.note(), ctx(a)));
    }

    @Operation(summary = "Compliance sign-off", description = "By someone other than the preparer: included balances move to unclaimed balances payable and the accounts close")
    @Permission(name = "Sign Off Unclaimed Run", code = "SIGN_OFF_UNCLAIMED_RUN")
    @PostMapping("/runs/{id}/sign-off")
    public ResponseEntity<?> signOff(@PathVariable UUID id, Authentication a) {
        return ok(service.signOff(id, ctx(a)));
    }

    @Operation(summary = "Record the remittance", description = "Paid to the authority: Dr unclaimed balances payable, Cr bank")
    @Permission(name = "Remit Unclaimed Balances", code = "REMIT_UNCLAIMED_BALANCES")
    @PostMapping("/runs/{id}/remittance")
    public ResponseEntity<?> remit(@PathVariable UUID id, @RequestBody UnclaimedBalances.Remittance body, Authentication a) {
        return ok(service.remit(id, body, ctx(a)));
    }

    @Operation(summary = "Restore to a returning customer", description = "Before remittance; by someone other than who signed off")
    @Permission(name = "Restore Unclaimed Balance", code = "RESTORE_UNCLAIMED_BALANCE")
    @PostMapping("/items/{id}/restore")
    public ResponseEntity<?> restore(@PathVariable UUID id, @RequestBody Reason body, Authentication a) {
        return ok(service.restore(id, body == null ? null : body.reason(), ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
