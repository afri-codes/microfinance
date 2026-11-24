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
import tz.com.microfinace.fieldOps.services.CommitteeService;

import java.util.UUID;

/** Credit committees of branches and regions (BP-03). */
@Tag(name = "Committee Controller", description = "Credit committees: members, chair and quorum")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/committees")
public class CommitteeController {
    private final CommitteeService committeeService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "List committees")
    @Permission(name = "View Committees", code = "VIEW_COMMITTEES")
    @GetMapping
    public ResponseEntity<?> getCommittees(Authentication authentication) {
        return apiResponseUtil.getResponse(committeeService.getCommittees(ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Committee details")
    @Permission(name = "View Committee", code = "VIEW_COMMITTEE")
    @GetMapping("/{id}")
    public ResponseEntity<?> getCommittee(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(committeeService.getCommittee(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Create a committee", description = "Exactly one chair; members must be active staff; quorum at most the number of members")
    @Permission(name = "Create Committee", code = "CREATE_COMMITTEE")
    @PostMapping
    public ResponseEntity<?> createCommittee(@RequestBody @Valid CommitteeRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(committeeService.createCommittee(request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Update a committee", description = "Replaces name, type, quorum and members")
    @Permission(name = "Update Committee", code = "UPDATE_COMMITTEE")
    @PutMapping("/{id}")
    public ResponseEntity<?> updateCommittee(@PathVariable UUID id, @RequestBody @Valid CommitteeRequest request, Authentication authentication) {
        return apiResponseUtil.getResponse(committeeService.updateCommittee(id, request, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Deactivate a committee")
    @Permission(name = "Deactivate Committee", code = "DEACTIVATE_COMMITTEE")
    @PostMapping("/{id}/deactivate")
    public ResponseEntity<?> deactivateCommittee(@PathVariable UUID id, Authentication authentication) {
        return apiResponseUtil.getResponse(committeeService.deactivateCommittee(id, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
