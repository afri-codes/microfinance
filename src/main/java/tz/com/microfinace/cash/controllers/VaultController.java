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

/** Branch vaults (BP-33). */
@Tag(name = "Vault Controller", description = "Vaults, bank movements, inter-branch transfers and counts")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/vaults")
public class VaultController {
    private final CashService cashService;
    private final tz.com.microfinace.cash.services.VaultCustodyService custody;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "List vaults")
    @Permission(name = "View Vaults", code = "VIEW_VAULTS")
    @GetMapping
    public ResponseEntity<?> getVaults(Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.getVaults(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Create a vault", description = "One per branch and currency")
    @Permission(name = "Create Vault", code = "CREATE_VAULT")
    @PostMapping
    public ResponseEntity<?> createVault(@RequestBody @Valid VaultRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.createVault(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Bank cash", description = "Vault to bank; a second person confirms")
    @Permission(name = "Request Vault Bank Deposit", code = "REQUEST_VAULT_BANK_DEPOSIT")
    @PostMapping("/{id}/bank-deposits")
    public ResponseEntity<?> bankDeposit(@PathVariable UUID id, @RequestBody @Valid AmountRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.requestBankMovement(id, true, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Fetch cash from the bank", description = "Bank to vault; a second person confirms")
    @Permission(name = "Request Vault Bank Withdrawal", code = "REQUEST_VAULT_BANK_WITHDRAWAL")
    @PostMapping("/{id}/bank-withdrawals")
    public ResponseEntity<?> bankWithdrawal(@PathVariable UUID id, @RequestBody @Valid AmountRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.requestBankMovement(id, false, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Send cash to another branch", description = "Confirmed by a second person, then received by the other branch")
    @Permission(name = "Request Vault Transfer", code = "REQUEST_VAULT_TRANSFER")
    @PostMapping("/{id}/transfers")
    public ResponseEntity<?> transfer(@PathVariable UUID id, @RequestBody @Valid TransferRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.requestTransfer(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Count the vault", description = "Recorded with its variance against the vault balance")
    @Permission(name = "Count Vault", code = "COUNT_VAULT")
    @PostMapping("/{id}/counts")
    public ResponseEntity<?> count(@PathVariable UUID id, @RequestBody @Valid CountRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.countVault(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Open the vault day", description = "First custodian's count by denomination (BP-33 step 1)")
    @Permission(name = "Open Vault Day", code = "OPEN_VAULT_DAY")
    @PostMapping("/{id}/days")
    public ResponseEntity<?> openDay(@PathVariable UUID id, @RequestBody tz.com.microfinace.cash.services.VaultCustodyService.VaultCount request,
                                     Authentication authentication) {
        return apiResponseUtil.getResponse(custody.open(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Vault days", description = "Opening and closing counts, variances, custodians, insurance exceptions")
    @Permission(name = "View Vault Days", code = "VIEW_VAULT_DAYS")
    @GetMapping("/{id}/days")
    public ResponseEntity<?> days(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(custody.days(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Second custodian confirms the opening", description = "Counts again; the counts must agree; a difference from the books needs a reason")
    @Permission(name = "Confirm Vault Opening", code = "CONFIRM_VAULT_OPENING")
    @PostMapping("/days/{dayId}/confirm-open")
    public ResponseEntity<?> confirmOpen(@PathVariable UUID dayId, @RequestBody tz.com.microfinace.cash.services.VaultCustodyService.VaultCount request,
                                         Authentication authentication) {
        return apiResponseUtil.getResponse(custody.confirmOpen(dayId, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Close the vault day", description = "Every till of the vault closed and no movement waiting; first custodian's count (BP-33 step 6)")
    @Permission(name = "Close Vault Day", code = "CLOSE_VAULT_DAY")
    @PostMapping("/days/{dayId}/close")
    public ResponseEntity<?> closeDay(@PathVariable UUID dayId, @RequestBody tz.com.microfinace.cash.services.VaultCustodyService.VaultCount request,
                                      Authentication authentication) {
        return apiResponseUtil.getResponse(custody.close(dayId, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Second custodian confirms the close", description = "Above the insurance limit, give insuranceException or bank the excess first")
    @Permission(name = "Confirm Vault Close", code = "CONFIRM_VAULT_CLOSE")
    @PostMapping("/days/{dayId}/confirm-close")
    public ResponseEntity<?> confirmClose(@PathVariable UUID dayId, @RequestBody tz.com.microfinace.cash.services.VaultCustodyService.VaultCount request,
                                          Authentication authentication) {
        return apiResponseUtil.getResponse(custody.confirmClose(dayId, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
