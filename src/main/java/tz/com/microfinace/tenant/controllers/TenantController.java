package tz.com.microfinace.tenant.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.tenant.dto.*;
import tz.com.microfinace.tenant.entities.RequestStatus;
import tz.com.microfinace.tenant.entities.StatusAction;
import tz.com.microfinace.tenant.entities.TenantStatus;
import tz.com.microfinace.tenant.services.TenantExitService;
import tz.com.microfinace.tenant.services.TenantService;

import java.util.UUID;

/** Platform administration of tenants (BP-01, BP-02). Every change needs two different platform admins. */
@Tag(name = "Tenant Controller", description = "Tenant onboarding, activation, suspension, settings, branding and features")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/platform/tenants")
public class TenantController {
    private final TenantService tenantService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;
    private final TenantExitService tenantExitService;
    private final tz.com.microfinace.tenant.services.CustomDomains customDomains;

    @Operation(summary = "Create a tenant (maker)", description = "The tenant stays PENDING until a different platform admin activates it")
    @Permission(name = "Create Tenant", code = "CREATE_TENANT")
    @PostMapping
    public ResponseEntity<?> createTenant(@RequestBody @Valid CreateTenantRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(tenantService.createTenant(request, authDetailsExtractor.getUserId(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "List tenants", description = "Optionally filter by status")
    @Permission(name = "View Tenants", code = "VIEW_TENANTS")
    @GetMapping
    public ResponseEntity<?> getTenants(@RequestParam(required = false) TenantStatus status,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "20") int size) {
        PageRequest pageable = PageRequest.of(page, Math.min(size, 200), Sort.by("createdAt").descending());
        return apiResponseUtil.getResponse(tenantService.getTenants(status, pageable), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Get a tenant")
    @Permission(name = "View Tenant", code = "VIEW_TENANT")
    @GetMapping("/{id}")
    public ResponseEntity<?> getTenant(@PathVariable UUID id) {
        return apiResponseUtil.getResponse(tenantService.getTenant(id), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update a tenant's profile and contacts", description = "Code, country and region cannot change")
    @Permission(name = "Update Tenant", code = "UPDATE_TENANT")
    @PutMapping("/{id}")
    public ResponseEntity<?> updateTenant(@PathVariable UUID id, @RequestBody @Valid UpdateTenantRequest request) {
        return apiResponseUtil.getResponse(tenantService.updateTenant(id, request), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Activate a tenant (checker)", description = "Refused if you created the tenant")
    @Permission(name = "Activate Tenant", code = "ACTIVATE_TENANT")
    @PostMapping("/{id}/activate")
    public ResponseEntity<?> activateTenant(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(tenantService.activateTenant(id, authDetailsExtractor.getUserId(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Request suspension (maker)", description = "Takes effect when a different platform admin approves")
    @Permission(name = "Suspend Tenant", code = "SUSPEND_TENANT")
    @PostMapping("/{id}/suspend")
    public ResponseEntity<?> suspendTenant(@PathVariable UUID id, @RequestBody @Valid StatusChangeRequest request,
                                           Authentication authentication) {
        return apiResponseUtil.getResponse(tenantService.requestStatusChange(id, StatusAction.SUSPEND, request.getReason(),
                authDetailsExtractor.getUserId(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Request reactivation (maker)", description = "Takes effect when a different platform admin approves")
    @Permission(name = "Reactivate Tenant", code = "REACTIVATE_TENANT")
    @PostMapping("/{id}/reactivate")
    public ResponseEntity<?> reactivateTenant(@PathVariable UUID id, @RequestBody @Valid StatusChangeRequest request,
                                              Authentication authentication) {
        return apiResponseUtil.getResponse(tenantService.requestStatusChange(id, StatusAction.REACTIVATE, request.getReason(),
                authDetailsExtractor.getUserId(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Request termination (maker)", description = "Takes effect when a different platform admin approves: sessions end, "
            + "all data is exported for the institution, kept for the retention period, then purged with a certificate (BP-02 step 8)")
    @Permission(name = "Terminate Tenant", code = "TERMINATE_TENANT")
    @PostMapping("/{id}/terminate")
    public ResponseEntity<?> terminateTenant(@PathVariable UUID id, @RequestBody @Valid StatusChangeRequest request,
                                             Authentication authentication) {
        return apiResponseUtil.getResponse(tenantService.requestStatusChange(id, StatusAction.TERMINATE, request.getReason(),
                authDetailsExtractor.getUserId(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "A terminated institution's exit", description = "Export file, its SHA-256, purge date and, after the purge, the certificate")
    @Permission(name = "View Tenant Exit", code = "VIEW_TENANT_EXIT")
    @GetMapping("/{id}/exit")
    public ResponseEntity<?> exit(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(tenantExitService.exit(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Export a terminated institution's data again")
    @Permission(name = "Export Tenant Exit Data", code = "EXPORT_TENANT_EXIT_DATA")
    @PostMapping("/{id}/exit/export")
    public ResponseEntity<?> reexport(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(tenantExitService.reexport(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Download the exit export (zip)")
    @Permission(name = "Download Tenant Exit Export", code = "DOWNLOAD_TENANT_EXIT_EXPORT")
    @tz.com.microfinace.auth.services.RequiresStepUp
    @GetMapping(value = "/{id}/exit/export/file", produces = "application/zip")
    public ResponseEntity<org.springframework.core.io.Resource> exportFile(@PathVariable UUID id, Authentication authentication) {
        java.nio.file.Path file = tenantExitService.exportFile(id, ctx(authentication));
        return ResponseEntity.ok().header("Content-Disposition", "attachment; filename=\"" + file.getFileName() + "\"")
                .body(new org.springframework.core.io.FileSystemResource(file));
    }

    @Operation(summary = "Custom domain status", description = "The TXT record to publish (name and value) and whether it was verified (BP-01 step 7)")
    @Permission(name = "View Tenant Domain", code = "VIEW_TENANT_DOMAIN")
    @GetMapping("/{id}/domain")
    public ResponseEntity<?> domain(@PathVariable UUID id, Authentication authentication) {
        ctx(authentication);
        return apiResponseUtil.getResponse(customDomains.status(id), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Verify the custom domain", description = "Looks up the TXT record; once verified the ingress issues the TLS certificate")
    @Permission(name = "Verify Tenant Domain", code = "VERIFY_TENANT_DOMAIN")
    @PostMapping("/{id}/domain/verify")
    public ResponseEntity<?> verifyDomain(@PathVariable UUID id, Authentication authentication) {
        ctx(authentication);
        return apiResponseUtil.getResponse(customDomains.verify(id), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Verified custom domains", description = "For the ingress and certificate automation")
    @Permission(name = "List Verified Domains", code = "LIST_VERIFIED_DOMAINS")
    @GetMapping("/domains/verified")
    public ResponseEntity<?> verifiedDomains(Authentication authentication) {
        ctx(authentication);
        return apiResponseUtil.getResponse(customDomains.verifiedDomains(), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "List suspension and reactivation requests", description = "status=PENDING_APPROVAL for the approval inbox")
    @Permission(name = "View Tenant Status Requests", code = "VIEW_TENANT_STATUS_REQUESTS")
    @GetMapping("/status-requests")
    public ResponseEntity<?> getStatusRequests(@RequestParam(required = false) RequestStatus status,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "20") int size) {
        PageRequest pageable = PageRequest.of(page, Math.min(size, 200), Sort.by("createdAt").descending());
        return apiResponseUtil.getResponse(tenantService.getStatusRequests(status, pageable), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve a suspension or reactivation (checker)", description = "Refused if you made the request")
    @Permission(name = "Approve Tenant Status Change", code = "APPROVE_TENANT_STATUS_CHANGE")
    @PostMapping("/status-requests/{requestId}/approve")
    public ResponseEntity<?> approveStatusRequest(@PathVariable UUID requestId, Authentication authentication) {
        return apiResponseUtil.getResponse(tenantService.decideStatusRequest(requestId, true,
                authDetailsExtractor.getUserId(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject a suspension or reactivation (checker)")
    @Permission(name = "Reject Tenant Status Change", code = "REJECT_TENANT_STATUS_CHANGE")
    @PostMapping("/status-requests/{requestId}/reject")
    public ResponseEntity<?> rejectStatusRequest(@PathVariable UUID requestId, Authentication authentication) {
        return apiResponseUtil.getResponse(tenantService.decideStatusRequest(requestId, false,
                authDetailsExtractor.getUserId(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Get a tenant's settings", description = "Base currency, time zone, language, fiscal year, interest method")
    @Permission(name = "View Tenant Settings", code = "VIEW_TENANT_SETTINGS")
    @GetMapping("/{id}/settings")
    public ResponseEntity<?> getSettings(@PathVariable UUID id) {
        return apiResponseUtil.getResponse(tenantService.getSettings(id), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update a tenant's settings")
    @Permission(name = "Update Tenant Settings", code = "UPDATE_TENANT_SETTINGS")
    @PutMapping("/{id}/settings")
    public ResponseEntity<?> updateSettings(@PathVariable UUID id, @RequestBody @Valid TenantSettingsDto request) {
        return apiResponseUtil.getResponse(tenantService.updateSettings(id, request), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Get a tenant's branding")
    @Permission(name = "View Tenant Branding", code = "VIEW_TENANT_BRANDING")
    @GetMapping("/{id}/branding")
    public ResponseEntity<?> getBranding(@PathVariable UUID id) {
        return apiResponseUtil.getResponse(tenantService.getBranding(id), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update a tenant's branding", description = "Logo, colours, SMS sender ID, email sender, custom domain")
    @Permission(name = "Update Tenant Branding", code = "UPDATE_TENANT_BRANDING")
    @PutMapping("/{id}/branding")
    public ResponseEntity<?> updateBranding(@PathVariable UUID id, @RequestBody @Valid TenantBrandingDto request) {
        return apiResponseUtil.getResponse(tenantService.updateBranding(id, request), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "List a tenant's features", description = "Every feature its plan offers, with whether it is on")
    @Permission(name = "View Tenant Features", code = "VIEW_TENANT_FEATURES")
    @GetMapping("/{id}/features")
    public ResponseEntity<?> getFeatures(@PathVariable UUID id) {
        return apiResponseUtil.getResponse(tenantService.getFeatures(id), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Switch a feature on or off", description = "Only features included in the tenant's plan")
    @Permission(name = "Update Tenant Features", code = "UPDATE_TENANT_FEATURES")
    @PutMapping("/{id}/features")
    public ResponseEntity<?> setFeature(@PathVariable UUID id, @RequestBody @Valid FeatureToggleRequest request) {
        return apiResponseUtil.getResponse(tenantService.setFeature(id, request), ResponseEnum.SUCCESS);
    }

    private tz.com.microfinace.auth.services.AuthContext ctx(Authentication authentication) {
        return tz.com.microfinace.auth.services.AuthContext.of(authentication, authDetailsExtractor);
    }
}
