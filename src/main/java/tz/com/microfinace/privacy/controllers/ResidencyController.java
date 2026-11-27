package tz.com.microfinace.privacy.controllers;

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
import tz.com.microfinace.privacy.entities.RegionMove;
import tz.com.microfinace.privacy.services.Residency;

import java.util.UUID;

/** Data residency: allowed regions, region moves and quarterly attestations (BP-47). */
@Tag(name = "Residency Controller", description = "Allowed hosting regions per country, region moves, residency attestations")
@RestController
@RequestMapping("/api/platform/residency")
@RequiredArgsConstructor
public class ResidencyController {
    private final Residency residency;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Regions allowed for a country", description = "residency.allowed-regions.<CC>; the country itself by default (BR-27)")
    @Permission(name = "View Allowed Regions", code = "VIEW_ALLOWED_REGIONS")
    @GetMapping("/allowed-regions/{country}")
    public ResponseEntity<?> allowed(@PathVariable String country, Authentication a) {
        ctx(a);
        return ok(residency.allowedRegions(country));
    }

    @Operation(summary = "Region moves of an institution")
    @Permission(name = "View Region Moves", code = "VIEW_REGION_MOVES")
    @GetMapping("/tenants/{tenantId}/moves")
    public ResponseEntity<?> moves(@PathVariable UUID tenantId, Authentication a) {
        return ok(residency.moves(tenantId, ctx(a)));
    }

    @Operation(summary = "Request a region move (maker)")
    @Permission(name = "Request Region Move", code = "REQUEST_REGION_MOVE")
    @PostMapping("/tenants/{tenantId}/moves")
    public ResponseEntity<?> request(@PathVariable UUID tenantId, @RequestBody Residency.MoveRequest body, Authentication a) {
        return ok(residency.requestMove(tenantId, body, ctx(a)));
    }

    @Operation(summary = "Next step of a region move", description = "APPROVED (another person) or REJECTED, FROZEN, COPIED (checksum), VERIFIED (checksum), SWITCHED, "
            + "OLD_COPIES_DESTROYED (certificate)")
    @Permission(name = "Advance Region Move", code = "ADVANCE_REGION_MOVE")
    @PostMapping("/moves/{moveId}/{step}")
    public ResponseEntity<?> advance(@PathVariable UUID moveId, @PathVariable RegionMove.Status step, @RequestBody(required = false) Residency.StepRequest body,
                                     Authentication a) {
        return ok(residency.advance(moveId, step, body, ctx(a)));
    }

    @Operation(summary = "Attest an institution's residency for this quarter")
    @Permission(name = "Attest Residency", code = "ATTEST_RESIDENCY")
    @PostMapping("/tenants/{tenantId}/attestations")
    public ResponseEntity<?> attest(@PathVariable UUID tenantId, @RequestBody Residency.AttestationRequest body, Authentication a) {
        return ok(residency.attest(tenantId, body, ctx(a)));
    }

    @Operation(summary = "Institutions not yet attested this quarter")
    @Permission(name = "View Unattested Residency", code = "VIEW_UNATTESTED_RESIDENCY")
    @GetMapping("/attestations/missing")
    public ResponseEntity<?> unattested(Authentication a) {
        return ok(residency.unattested(ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
