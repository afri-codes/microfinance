package tz.com.microfinace.collateral.controllers;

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
import tz.com.microfinace.collateral.entities.CollateralSettings;
import tz.com.microfinace.collateral.services.CollateralRegister;

import java.util.UUID;

/** The collateral register: assets, valuations, liens and their release (BP-19, BP-26). */
@Tag(name = "Collateral Controller", description = "Collateral register: assets, valuations (four-eyes), liens perfected by a second person, release on repayment")
@RestController
@RequestMapping("/api/collateral")
@RequiredArgsConstructor
public class CollateralController {
    private final CollateralRegister service;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    public record Decision(Boolean approve, String comment) {
    }

    public record Reason(String reason) {
    }

    public record ReleaseRequest(UUID releaseFileId) {
    }

    public record Enforcement(UUID legalCaseId) {
    }

    @Operation(summary = "Registered assets", description = "All, or one owner's")
    @Permission(name = "View Collateral", code = "VIEW_COLLATERAL")
    @GetMapping("/assets")
    public ResponseEntity<?> assets(@RequestParam(required = false) UUID ownerCustomerId, Authentication a) {
        return ok(service.assets(ownerCustomerId, ctx(a)));
    }

    @Operation(summary = "An asset", description = "With its valuations, liens and the value still free to pledge")
    @Permission(name = "View Collateral Asset", code = "VIEW_COLLATERAL_ASSET")
    @GetMapping("/assets/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(service.get(id, ctx(a)));
    }

    @Operation(summary = "Register an asset", description = "Once per type and reference (title deed, registration, serial)")
    @Permission(name = "Register Collateral", code = "REGISTER_COLLATERAL")
    @PostMapping("/assets")
    public ResponseEntity<?> register(@RequestBody CollateralRegister.AssetRequest body, Authentication a) {
        return ok(service.register(body, ctx(a)));
    }

    @Operation(summary = "Update an asset", description = "Description, location, insurance, documents")
    @Permission(name = "Update Collateral", code = "UPDATE_COLLATERAL")
    @PutMapping("/assets/{id}")
    public ResponseEntity<?> update(@PathVariable UUID id, @RequestBody CollateralRegister.AssetRequest body, Authentication a) {
        return ok(service.update(id, body, ctx(a)));
    }

    @Operation(summary = "Withdraw an asset", description = "Only with no lien on it")
    @Permission(name = "Withdraw Collateral", code = "WITHDRAW_COLLATERAL")
    @PostMapping("/assets/{id}/withdraw")
    public ResponseEntity<?> withdraw(@PathVariable UUID id, @RequestBody Reason body, Authentication a) {
        return ok(service.withdraw(id, body == null ? null : body.reason(), ctx(a)));
    }

    @Operation(summary = "Record a valuation", description = "Valuer, date, market and forced-sale values, report")
    @Permission(name = "Record Collateral Valuation", code = "RECORD_COLLATERAL_VALUATION")
    @PostMapping("/assets/{id}/valuations")
    public ResponseEntity<?> valuation(@PathVariable UUID id, @RequestBody CollateralRegister.ValuationRequest body, Authentication a) {
        return ok(service.recordValuation(id, body, ctx(a)));
    }

    @Operation(summary = "Accept or reject a valuation", description = "By someone other than who recorded it")
    @Permission(name = "Approve Collateral Valuation", code = "APPROVE_COLLATERAL_VALUATION")
    @PostMapping("/valuations/{id}/decision")
    public ResponseEntity<?> decideValuation(@PathVariable UUID id, @RequestBody Decision body, Authentication a) {
        return ok(service.decideValuation(id, Boolean.TRUE.equals(body.approve()), body.comment(), ctx(a)));
    }

    @Operation(summary = "Pledge an asset to a loan application", description = "Up to its forced-sale value not already pledged; a third party's asset needs their consent")
    @Permission(name = "Pledge Collateral", code = "PLEDGE_COLLATERAL")
    @PostMapping("/pledges")
    public ResponseEntity<?> pledge(@RequestBody CollateralRegister.PledgeRequest body, Authentication a) {
        return ok(service.pledge(body, ctx(a)));
    }

    @Operation(summary = "Liens of an application")
    @Permission(name = "View Collateral Liens", code = "VIEW_COLLATERAL_LIENS")
    @GetMapping("/pledges")
    public ResponseEntity<?> pledges(@RequestParam UUID applicationId, Authentication a) {
        return ok(service.pledgesOfApplication(applicationId, ctx(a)));
    }

    @Operation(summary = "Perfect a lien", description = "A second person confirms the registered charge; savings get a lien hold")
    @Permission(name = "Perfect Collateral Lien", code = "PERFECT_COLLATERAL_LIEN")
    @PostMapping("/pledges/{id}/perfect")
    public ResponseEntity<?> perfect(@PathVariable UUID id, @RequestBody(required = false) CollateralRegister.Perfection body, Authentication a) {
        return ok(service.perfect(id, body, ctx(a)));
    }

    @Operation(summary = "Cancel a lien before the payout")
    @Permission(name = "Cancel Collateral Lien", code = "CANCEL_COLLATERAL_LIEN")
    @PostMapping("/pledges/{id}/cancel")
    public ResponseEntity<?> cancel(@PathVariable UUID id, @RequestBody Reason body, Authentication a) {
        return ok(service.cancel(id, body == null ? null : body.reason(), ctx(a)));
    }

    @Operation(summary = "Ask to release a lien", description = "Once the loan is repaid, with the discharge letter")
    @Permission(name = "Request Collateral Release", code = "REQUEST_COLLATERAL_RELEASE")
    @PostMapping("/pledges/{id}/release")
    public ResponseEntity<?> requestRelease(@PathVariable UUID id, @RequestBody(required = false) ReleaseRequest body, Authentication a) {
        return ok(service.requestRelease(id, body == null ? null : body.releaseFileId(), ctx(a)));
    }

    @Operation(summary = "Approve a release", description = "By someone other than who asked")
    @Permission(name = "Approve Collateral Release", code = "APPROVE_COLLATERAL_RELEASE")
    @PostMapping("/pledges/{id}/release/approve")
    public ResponseEntity<?> approveRelease(@PathVariable UUID id, Authentication a) {
        return ok(service.approveRelease(id, ctx(a)));
    }

    @Operation(summary = "Enforce a lien", description = "Through the loan's legal case: the asset is repossessed")
    @Permission(name = "Enforce Collateral Lien", code = "ENFORCE_COLLATERAL_LIEN")
    @PostMapping("/pledges/{id}/enforce")
    public ResponseEntity<?> enforce(@PathVariable UUID id, @RequestBody Enforcement body, Authentication a) {
        return ok(service.enforce(id, body == null ? null : body.legalCaseId(), ctx(a)));
    }

    @Operation(summary = "Work list", description = "Liens to release, revaluations due, insurance expiring")
    @Permission(name = "View Collateral Work List", code = "VIEW_COLLATERAL_DUE")
    @GetMapping("/due")
    public ResponseEntity<?> due(Authentication a) {
        return ok(service.due(ctx(a)));
    }

    @Operation(summary = "Collateral policy")
    @Permission(name = "View Collateral Settings", code = "VIEW_COLLATERAL_SETTINGS")
    @GetMapping("/settings")
    public ResponseEntity<?> settings(Authentication a) {
        return ok(service.getSettings(ctx(a)));
    }

    @Operation(summary = "Change the collateral policy", description = "Cover %, valuation age, revaluation months, insurance notice")
    @Permission(name = "Manage Collateral Settings", code = "MANAGE_COLLATERAL_SETTINGS")
    @PutMapping("/settings")
    public ResponseEntity<?> saveSettings(@RequestBody CollateralSettings body, Authentication a) {
        return ok(service.saveSettings(body, ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
