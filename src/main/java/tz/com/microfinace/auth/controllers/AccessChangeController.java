package tz.com.microfinace.auth.controllers;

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
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import tz.com.microfinace.auth.dto.DecisionDto;
import tz.com.microfinace.auth.entities.ApprovalStatus;
import tz.com.microfinace.auth.services.AccessChangeService;
import tz.com.microfinace.auth.services.AuthContext;

import java.util.UUID;

/** The checker's inbox for role assignments and role permission changes (FR-IAM-04). */
@Tag(name = "Access Change Controller", description = "Approve or reject role and permission changes")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/access-change-requests")
public class AccessChangeController {
    private final AccessChangeService accessChangeService;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "List access change requests", description = "status=PENDING_APPROVAL for the approval inbox")
    @Permission(name = "Get Access Change Requests", code = "GET_ACCESS_CHANGE_REQUESTS")
    @GetMapping
    public ResponseEntity<?> getRequests(@RequestParam(required = false) ApprovalStatus status,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size,
                                         Authentication authentication) {
        PageRequest pageable = PageRequest.of(page, Math.min(size, 200), Sort.by("createdAt").descending());
        return apiResponseUtil.getResponse(accessChangeService.getRequests(status, pageable, ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Approve a change (checker)", description = "Refused if you made the request")
    @Permission(name = "Approve Access Change", code = "APPROVE_ACCESS_CHANGE")
    @PostMapping("/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable UUID id, @RequestBody(required = false) @Valid DecisionDto decision,
                                     Authentication authentication) {
        return apiResponseUtil.getResponse(accessChangeService.approve(id, decision == null ? null : decision.getComment(),
                ctx(authentication)), ResponseEnum.SUCCESS);
    }

    @Operation(summary = "Reject a change (checker)")
    @Permission(name = "Reject Access Change", code = "REJECT_ACCESS_CHANGE")
    @PostMapping("/{id}/reject")
    public ResponseEntity<?> reject(@PathVariable UUID id, @RequestBody(required = false) @Valid DecisionDto decision,
                                    Authentication authentication) {
        return apiResponseUtil.getResponse(accessChangeService.reject(id, decision == null ? null : decision.getComment(),
                ctx(authentication)), ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication authentication) {
        return AuthContext.of(authentication, authDetailsExtractor);
    }
}
