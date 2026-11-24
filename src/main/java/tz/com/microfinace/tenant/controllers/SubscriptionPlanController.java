package tz.com.microfinace.tenant.controllers;

import afriSecurity.annotations.Permission;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.ApiResponseUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tz.com.microfinace.tenant.services.TenantService;

@Tag(name = "Subscription Plan Controller", description = "Plans with their limits and features (FR-TEN-02)")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/platform/plans")
public class SubscriptionPlanController {
    private final TenantService tenantService;
    private final ApiResponseUtil apiResponseUtil;

    @Operation(summary = "List subscription plans")
    @Permission(name = "View Subscription Plans", code = "VIEW_SUBSCRIPTION_PLANS")
    @GetMapping
    public ResponseEntity<?> getPlans() {
        return apiResponseUtil.getResponse(tenantService.getPlans(), ResponseEnum.SUCCESS);
    }
}
