package tz.com.microfinace.auth.controllers;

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
import tz.com.microfinace.auth.services.AccessReviewService;
import tz.com.microfinace.auth.services.AuthContext;

import java.util.UUID;

/** Periodic access recertification (BP-41). */
@Tag(name = "Access Review Controller", description = "Recertify staff access: keep, reduce or lock each user; unreviewed users are locked at the deadline")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/access-reviews")
public class AccessReviewController {
    private final AccessReviewService service;
    private final ApiResponseUtil apiResponseUtil;
    private final AuthDetailsExtractor authDetailsExtractor;

    @Operation(summary = "Access reviews")
    @Permission(name = "View Access Reviews", code = "VIEW_ACCESS_REVIEWS")
    @GetMapping
    public ResponseEntity<?> reviews(Authentication a) {
        return ok(service.reviews(ctx(a)));
    }

    @Operation(summary = "An access review", description = "Every user with their roles, last sign-in, dormancy and decision")
    @Permission(name = "View Access Review", code = "VIEW_ACCESS_REVIEW")
    @GetMapping("/{id}")
    public ResponseEntity<?> get(@PathVariable UUID id, Authentication a) {
        return ok(service.get(id, ctx(a)));
    }

    @Operation(summary = "Start an access review", description = "Period, deadline, dormant days (default 90)")
    @Permission(name = "Start Access Review", code = "START_ACCESS_REVIEW")
    @PostMapping
    public ResponseEntity<?> start(@RequestBody AccessReviewService.StartRequest body, Authentication a) {
        return ok(service.start(body, ctx(a)));
    }

    @Operation(summary = "Decide a user's access", description = "KEEP, REDUCE (keepRoleIds; a role change for approval) or LOCK; never your own")
    @Permission(name = "Decide Access Review", code = "DECIDE_ACCESS_REVIEW")
    @PostMapping("/items/{itemId}/decision")
    public ResponseEntity<?> decide(@PathVariable UUID itemId, @RequestBody AccessReviewService.DecisionRequest body, Authentication a) {
        return ok(service.decide(itemId, body, ctx(a)));
    }

    @Operation(summary = "Close an access review", description = "By someone other than who started it, once every user is decided")
    @Permission(name = "Close Access Review", code = "CLOSE_ACCESS_REVIEW")
    @PostMapping("/{id}/close")
    public ResponseEntity<?> close(@PathVariable UUID id, Authentication a) {
        return ok(service.close(id, ctx(a)));
    }

    private ResponseEntity<?> ok(Object body) {
        return apiResponseUtil.getResponse(body, ResponseEnum.SUCCESS);
    }

    private AuthContext ctx(Authentication a) {
        return AuthContext.of(a, authDetailsExtractor);
    }
}
