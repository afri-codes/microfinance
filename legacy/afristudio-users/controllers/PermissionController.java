package tz.com.microfinace.auth.users.controllers;

import afriSecurity.annotations.Permission;
import afriUtils.responses.ApiResponseUtil;
import afristudio.users.services.RolePermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("api/permissions")
@RequiredArgsConstructor
public class
PermissionController {
    private final RolePermissionService rolePermissionService;
    private final ApiResponseUtil apiResponseUtil;
    @Permission(name = "Get all permissions", code = "GET_PERMISSIONS")
    @GetMapping
    private ResponseEntity<?> getAllPermissions(@RequestParam(required = false) List<String> services){
        return  apiResponseUtil.getResponse(rolePermissionService.getPermissions(services));
    }

}
