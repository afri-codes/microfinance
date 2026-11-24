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
import tz.com.microfinace.fieldOps.services.FieldAssignmentService;

import java.util.UUID;

/** Which branches and centres each field officer covers. */
@Tag(name = "Field Assignment Controller", description = "Assign field officers to branches, service centres and village centres")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/field-assignments")
public class FieldAssignmentController {
    private final FieldAssignmentService fieldAssignmentService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Current assignments", description = "Of an officer, a unit, or both")
    @Permission(name = "View Field Assignments", code = "VIEW_FIELD_ASSIGNMENTS")
    @GetMapping
    public ResponseEntity<?> getCurrent(@RequestParam(required = false) UUID officerUserId,
                                        @RequestParam(required = false) UUID orgUnitId,
                                        Authentication authentication) {
        return apiResponseUtil.getResponse(fieldAssignmentService.getCurrent(officerUserId, orgUnitId, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Assign an officer")
    @Permission(name = "Create Field Assignment", code = "CREATE_FIELD_ASSIGNMENT")
    @PostMapping
    public ResponseEntity<?> assign(@RequestBody @Valid FieldAssignmentRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(fieldAssignmentService.assign(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "End an assignment", description = "Kept as history")
    @Permission(name = "End Field Assignment", code = "END_FIELD_ASSIGNMENT")
    @PostMapping("/{id}/end")
    public ResponseEntity<?> end(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(fieldAssignmentService.end(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
