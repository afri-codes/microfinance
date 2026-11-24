package tz.com.microfinace.auth.controllers;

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
import tz.com.microfinace.auth.services.RoleService;

@Tag(name = "Permission Controller", description = "Permissions that can be granted to roles")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/permissions")
public class PermissionController {
    private final RoleService roleService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "List grantable permissions", description = "Institutions see tenant permissions only; the platform sees all")
    @Permission(name = "Get all permissions", code = "GET_PERMISSIONS")
    @GetMapping
    public ResponseEntity<?> getPermissions(Authentication authentication) {
        return apiResponseUtil.getResponse(roleService.getPermissions(AuthContext.of(authentication, authDetailsExtractor)), ResponseEnum.SUCCESS);
    }
}
