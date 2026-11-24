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
import tz.com.microfinace.auth.dto.AccessChangeDto;
import tz.com.microfinace.auth.dto.RoleDto;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.RoleService;

import java.util.UUID;

/** Roles of the caller's institution. A role's permissions change only with a second person's approval. */
@Tag(name = "Role Controller", description = "Roles and their permissions")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/roles")
public class RoleController {
    private final RoleService roleService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "List roles")
    @Permission(name = "Get All Roles", code = "GET_ALL_ROLES")
    @GetMapping
    public ResponseEntity<?> getRoles(Authentication authentication) {
        return apiResponseUtil.getResponse(roleService.getRoles(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Get a role")
    @Permission(name = "Get Role By Id", code = "GET_ROLE_BY_ID")
    @GetMapping("/{id}")
    public ResponseEntity<?> getRole(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(roleService.getRole(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Add a role", description = "Starts without permissions; request them with PUT /{id}/permissions")
    @Permission(name = "Add Role", code = "ADD_ROLE")
    @PostMapping
    public ResponseEntity<?> createRole(@RequestBody @Valid RoleDto roleDto, Authentication authentication) {
        return apiResponseUtil.getResponse(roleService.createRole(roleDto, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Rename or describe a role", description = "Built-in roles cannot be changed")
    @Permission(name = "Update Role", code = "UPDATE_ROLE")
    @PutMapping("/{id}")
    public ResponseEntity<?> updateRole(@PathVariable UUID id, @RequestBody @Valid RoleDto roleDto, Authentication authentication) {
        return apiResponseUtil.getResponse(roleService.updateRole(id, roleDto, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Delete a role", description = "Only roles no user holds; built-in roles cannot be deleted")
    @Permission(name = "Delete Role", code = "DELETE_ROLE")
    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteRole(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(roleService.deleteRole(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Request a permission change (maker)", description = "ids = the complete new set of permission ids; applied when a different user approves")
    @Permission(name = "Update Role With Permissions", code = "UPDATE_ROLE_WITH_PERMISSIONS")
    @PutMapping("/{id}/permissions")
    public ResponseEntity<?> changePermissions(@PathVariable UUID id, @RequestBody @Valid AccessChangeDto dto, Authentication authentication) {
        return apiResponseUtil.getResponse(roleService.requestPermissionChange(id, dto, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
