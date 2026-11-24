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

/** Teller tills (BP-33). */
@Tag(name = "Till Controller", description = "Tills, their tellers and limits")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/tills")
public class TillController {
    private final CashService cashService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "List tills")
    @Permission(name = "View Tills", code = "VIEW_TILLS")
    @GetMapping
    public ResponseEntity<?> getTills(Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.getTills(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Create a till", description = "Fed from a vault; one active till per teller")
    @Permission(name = "Create Till", code = "CREATE_TILL")
    @PostMapping
    public ResponseEntity<?> createTill(@RequestBody @Valid TillRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.createTill(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update a till", description = "Teller and limits; not while a session is open")
    @Permission(name = "Update Till", code = "UPDATE_TILL")
    @PutMapping("/{id}")
    public ResponseEntity<?> updateTill(@PathVariable UUID id, @RequestBody @Valid TillUpdateRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.updateTill(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Deactivate a till")
    @Permission(name = "Deactivate Till", code = "DEACTIVATE_TILL")
    @PostMapping("/{id}/deactivate")
    public ResponseEntity<?> deactivateTill(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.deactivateTill(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Open the till for the day", description = "By the till's teller; starts empty")
    @Permission(name = "Open Till Session", code = "OPEN_TILL_SESSION")
    @PostMapping("/{id}/sessions")
    public ResponseEntity<?> openSession(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(cashService.openSession(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
