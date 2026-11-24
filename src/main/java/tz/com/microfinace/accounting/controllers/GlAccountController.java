package tz.com.microfinace.accounting.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.accounting.dto.*;
import tz.com.microfinace.accounting.entities.*;
import tz.com.microfinace.accounting.services.*;
import tz.com.microfinace.auth.services.AuthContext;

import java.time.LocalDate;
import java.util.UUID;

/** Chart of accounts (BP-36). */
@Tag(name = "GL Account Controller", description = "Chart of accounts: header and posting accounts")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/gl-accounts")
public class GlAccountController {
    private final ChartService chartService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "List accounts", description = "Flat, ordered by code; the default chart is loaded on first use")
    @Permission(name = "View GL Accounts", code = "VIEW_GL_ACCOUNTS")
    @GetMapping
    public ResponseEntity<?> getAccounts(@RequestParam(required = false) AccountType type,
                                         @RequestParam(defaultValue = "false") boolean includeInactive,
                                         Authentication authentication) {
        return apiResponseUtil.getResponse(chartService.getAccounts(type, includeInactive, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Chart as a tree")
    @Permission(name = "View GL Account Tree", code = "VIEW_GL_ACCOUNT_TREE")
    @GetMapping("/tree")
    public ResponseEntity<?> getTree(Authentication authentication) {
        return apiResponseUtil.getResponse(chartService.getTree(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Account details")
    @Permission(name = "View GL Account", code = "VIEW_GL_ACCOUNT")
    @GetMapping("/{id}")
    public ResponseEntity<?> getAccount(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(chartService.getAccount(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Create an account", description = "Under a header account of the same type")
    @Permission(name = "Create GL Account", code = "CREATE_GL_ACCOUNT")
    @PostMapping
    public ResponseEntity<?> createAccount(@RequestBody @Valid GlAccountRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(chartService.createAccount(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update an account", description = "Name, parent and description")
    @Permission(name = "Update GL Account", code = "UPDATE_GL_ACCOUNT")
    @PutMapping("/{id}")
    public ResponseEntity<?> updateAccount(@PathVariable UUID id, @RequestBody @Valid GlAccountUpdateRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(chartService.updateAccount(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Deactivate an account", description = "Only with a zero balance and no active sub-accounts")
    @Permission(name = "Deactivate GL Account", code = "DEACTIVATE_GL_ACCOUNT")
    @PostMapping("/{id}/deactivate")
    public ResponseEntity<?> deactivateAccount(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(chartService.deactivateAccount(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Activate an account")
    @Permission(name = "Activate GL Account", code = "ACTIVATE_GL_ACCOUNT")
    @PostMapping("/{id}/activate")
    public ResponseEntity<?> activateAccount(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(chartService.activateAccount(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
