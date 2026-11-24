package tz.com.microfinace.keySecrets.controllers;

import afriSecurity.annotations.Permission;
import afriSecurity.security.AuthDetailsExtractor;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.keySecrets.services.IntegrationSecrets;

import java.util.Map;
import java.util.UUID;

/** Integration credentials, write-only (MF-DEV-06 4.4): the institution's own, or a tenant's from the platform at onboarding. */
@Tag(name = "Integration Secret Controller", description = "Write-only provider credentials kept in Vault; reads show metadata only")
@RestController
@RequiredArgsConstructor
public class IntegrationSecretController {
    private final IntegrationSecrets secrets;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Credential metadata", description = "Version, dates and field names; never the values")
    @Permission(name = "View Integration Secret", code = "VIEW_INTEGRATION_SECRET")
    @GetMapping("/api/integration-secrets/{provider}")
    public ResponseEntity<?> metadata(@PathVariable String provider, Authentication authentication) {
        return apiResponseUtil.getResponse(secrets.metadata(tenant(authentication), provider), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Store credentials", description = "Replaces the institution's credentials for the provider (a new version)")
    @Permission(name = "Write Integration Secret", code = "WRITE_INTEGRATION_SECRET")
    @PutMapping("/api/integration-secrets/{provider}")
    public ResponseEntity<?> write(@PathVariable String provider, @RequestBody Map<String, String> values, Authentication authentication) {
        return apiResponseUtil.getResponse(secrets.write(tenant(authentication), provider, values), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Store a tenant's credentials", description = "Platform staff during onboarding (BP-01 step 9)")
    @Permission(name = "Write Tenant Integration Secret", code = "WRITE_TENANT_INTEGRATION_SECRET")
    @PutMapping("/api/platform/tenants/{tenantId}/integration-secrets/{provider}")
    public ResponseEntity<?> writeForTenant(@PathVariable UUID tenantId, @PathVariable String provider, @RequestBody Map<String, String> values) {
        return apiResponseUtil.getResponse(secrets.write(tenantId, provider, values), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "A tenant's credential metadata")
    @Permission(name = "View Tenant Integration Secret", code = "VIEW_TENANT_INTEGRATION_SECRET")
    @GetMapping("/api/platform/tenants/{tenantId}/integration-secrets/{provider}")
    public ResponseEntity<?> metadataForTenant(@PathVariable UUID tenantId, @PathVariable String provider) {
        return apiResponseUtil.getResponse(secrets.metadata(tenantId, provider), ResponseEnum.SUCCESS);
    }

    private UUID tenant(Authentication authentication) {
        AuthContext ctx = AuthContext.of(authentication, authDetailsExtractor);
        if (ctx.isPlatform()) throw new AfriException("Institution staff only; platform staff use /api/platform/tenants/{id}/...", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
