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
import tz.com.microfinace.fieldOps.services.StaffService;

import java.util.UUID;

/** Where staff work, transfers and portfolio handover (BP-03). */
@Tag(name = "Staff Controller", description = "Staff profiles, transfers between units and customer portfolio handover")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/staff-profiles")
public class StaffController {
    private final StaffService staffService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "List staff", description = "Optionally of one unit")
    @Permission(name = "View Staff Profiles", code = "VIEW_STAFF_PROFILES")
    @GetMapping
    public ResponseEntity<?> getStaff(@RequestParam(required = false) UUID orgUnitId, Authentication authentication) {
        return apiResponseUtil.getResponse(staffService.getStaff(orgUnitId, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Staff profile", description = "With transfer history")
    @Permission(name = "View Staff Profile", code = "VIEW_STAFF_PROFILE")
    @GetMapping("/{id}")
    public ResponseEntity<?> getStaffProfile(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(staffService.getStaffProfile(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Create a staff profile", description = "Places an institution user at a unit; sets the user's branch")
    @Permission(name = "Create Staff Profile", code = "CREATE_STAFF_PROFILE")
    @PostMapping
    public ResponseEntity<?> createStaffProfile(@RequestBody @Valid StaffProfileRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(staffService.createStaffProfile(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update a staff profile", description = "Deactivation is refused while the officer has customers")
    @Permission(name = "Update Staff Profile", code = "UPDATE_STAFF_PROFILE")
    @PutMapping("/{id}")
    public ResponseEntity<?> updateStaffProfile(@PathVariable UUID id, @RequestBody @Valid StaffUpdateRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(staffService.updateStaffProfile(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Transfer to another unit", description = "Hands customers to the successor and ends field assignments")
    @Permission(name = "Transfer Staff", code = "TRANSFER_STAFF")
    @PostMapping("/{id}/transfer")
    public ResponseEntity<?> transferStaff(@PathVariable UUID id, @RequestBody @Valid StaffTransferRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(staffService.transferStaff(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Hand over a portfolio", description = "Moves every open customer of one officer to another; returns the number moved")
    @Permission(name = "Transfer Officer Portfolio", code = "TRANSFER_OFFICER_PORTFOLIO")
    @PostMapping("/portfolio-transfers")
    public ResponseEntity<?> transferPortfolio(@RequestBody @Valid PortfolioTransferRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(staffService.transferPortfolio(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
