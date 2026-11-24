package tz.com.microfinace.fieldOps.controllers;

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
import tz.com.microfinace.fieldOps.dto.*;
import tz.com.microfinace.fieldOps.entities.OrgUnitStatus;
import tz.com.microfinace.fieldOps.entities.OrgUnitType;
import tz.com.microfinace.fieldOps.services.OrgUnitService;

import java.util.UUID;

/** The institution's hierarchy and branch administration (FR-TEN-11, BP-03). */
@Tag(name = "Org Unit Controller", description = "Head office, regions, branches, service centres and village centres")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/org-units")
public class OrgUnitController {
    private final OrgUnitService orgUnitService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Hierarchy tree", description = "Nested from the head office (created automatically if missing)")
    @Permission(name = "View Org Unit Tree", code = "VIEW_ORG_UNIT_TREE")
    @GetMapping("/tree")
    public ResponseEntity<?> getTree(Authentication authentication) {
        return apiResponseUtil.getResponse(orgUnitService.getTree(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "List units", description = "Filter by type and status")
    @Permission(name = "View Org Units", code = "VIEW_ORG_UNITS")
    @GetMapping
    public ResponseEntity<?> getUnits(@RequestParam(required = false) OrgUnitType type,
                                      @RequestParam(required = false) OrgUnitStatus status,
                                      Authentication authentication) {
        return apiResponseUtil.getResponse(orgUnitService.getUnits(type, status, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Unit details")
    @Permission(name = "View Org Unit", code = "VIEW_ORG_UNIT")
    @GetMapping("/{id}")
    public ResponseEntity<?> getUnit(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(orgUnitService.getUnit(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Create a unit", description = "Region or branch under the head office or a region; service centre under a branch; village centre under a branch or service centre")
    @Permission(name = "Create Org Unit", code = "CREATE_ORG_UNIT")
    @PostMapping
    public ResponseEntity<?> createUnit(@RequestBody @Valid OrgUnitRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(orgUnitService.createUnit(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update unit details", description = "Code, type and parent do not change here")
    @Permission(name = "Update Org Unit", code = "UPDATE_ORG_UNIT")
    @PutMapping("/{id}")
    public ResponseEntity<?> updateUnit(@PathVariable UUID id, @RequestBody @Valid OrgUnitUpdateRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(orgUnitService.updateUnit(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Move a unit", description = "Moves the unit with everything below it")
    @Permission(name = "Move Org Unit", code = "MOVE_ORG_UNIT")
    @PostMapping("/{id}/move")
    public ResponseEntity<?> moveUnit(@PathVariable UUID id, @RequestBody @Valid MoveRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(orgUnitService.moveUnit(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Request a cash limit change", description = "Applies when a different user approves")
    @Permission(name = "Request Cash Limit Change", code = "REQUEST_CASH_LIMIT_CHANGE")
    @PostMapping("/{id}/cash-limit")
    public ResponseEntity<?> requestCashLimit(@PathVariable UUID id, @RequestBody @Valid CashLimitRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(orgUnitService.requestCashLimit(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve the cash limit change", description = "Refused for the user who requested it")
    @Permission(name = "Approve Cash Limit Change", code = "APPROVE_CASH_LIMIT_CHANGE")
    @PostMapping("/{id}/cash-limit/approve")
    public ResponseEntity<?> approveCashLimit(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(orgUnitService.approveCashLimit(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject the cash limit change")
    @Permission(name = "Reject Cash Limit Change", code = "REJECT_CASH_LIMIT_CHANGE")
    @PostMapping("/{id}/cash-limit/reject")
    public ResponseEntity<?> rejectCashLimit(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(orgUnitService.rejectCashLimit(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Close a unit", description = "Refused while units, staff, field assignments, committees, users or open customers remain")
    @Permission(name = "Close Org Unit", code = "CLOSE_ORG_UNIT")
    @PostMapping("/{id}/close")
    public ResponseEntity<?> closeUnit(@PathVariable UUID id, @RequestBody @Valid ReasonDto request, Authentication authentication) {
        return apiResponseUtil.getResponse(orgUnitService.closeUnit(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
