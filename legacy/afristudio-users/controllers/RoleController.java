package tz.com.microfinace.auth.users.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.responses.ApiResponseUtil;
import afristudio.dto.RoleDto;
import afristudio.dto.RolePermissionDto;
import afristudio.users.services.AfriStudioUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("api/roles")
@RequiredArgsConstructor
@Tag(name = "Roles Controller", description = "Handles roles and permissions management actions")
public class RoleController {
    private final AfriStudioUserService afriStudioUserService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;



    @Operation(summary = "Get all roles",description = "Get a list of all roles")
    @Permission(name = "Get All Roles", code = "GET_ALL_ROLES")
    @GetMapping
    public ResponseEntity<?> getRoles(){
        var roles = afriStudioUserService.getRoles();
        return apiResponseUtil.getResponse(roles);
    }

    @Operation(summary = "Get role by Id",description = "Get role by given Id")
    @Permission(name = "Get Role By Id", code = "GET_ROLE_BY_ID")
    @GetMapping("/{id}")
    public ResponseEntity<?> getRoleById(@PathVariable (name = "id") String roleId){
        var role = afriStudioUserService.getRoleById(UUID.fromString(roleId));
        return apiResponseUtil.getResponse(role);
    }

    @Operation(summary = "Delete role by Id",description = "Delete role by given Id")
    @Permission(name = "Delete Role", code = "DELETE_ROLE")
    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteRoleById(@PathVariable (name = "id") String roleId,Authentication authentication){
        var role = afriStudioUserService.deleteRoleById(UUID.fromString(roleId),authDetailsExtractor.getUserId(authentication));
        return apiResponseUtil.getResponse(role);
    }

    @Operation(summary = "Add role",description = "Add role")
    @Permission(name = "Add Role", code = "ADD_ROLE")
    @PostMapping
    public ResponseEntity<?> addRole(@RequestBody @Valid RoleDto roleDto, Authentication authentication){
        var role = afriStudioUserService.addRole(roleDto,authDetailsExtractor.getUserId(authentication));
        return apiResponseUtil.getResponse(role);
    }
    @Operation(summary = "Update role",description = "Update role information")
    @Permission(name = "Update Role", code = "UPDATE_ROLE")
    @PutMapping
    public ResponseEntity<?> updateRole(@RequestBody @Valid RoleDto roleDto, Authentication authentication){
        var role = afriStudioUserService.updateRole(roleDto,authDetailsExtractor.getUserId(authentication));
        return apiResponseUtil.getResponse(role);
    }

    @Operation(summary = "Update role",description = "Update role information")
    @Permission(name = "Update Role With Permissions", code = "UPDATE_ROLE_WITH_PERMISSIONS")
    @PutMapping("/permissions")
    public ResponseEntity<?> updateRoleWithPermissions(@RequestBody @Valid RolePermissionDto rolePermissionDto, Authentication authentication){
        var role = afriStudioUserService.updateRoleWithPermission(rolePermissionDto,authDetailsExtractor.getUserId(authentication));
        return apiResponseUtil.getResponse(role);
    }
}
