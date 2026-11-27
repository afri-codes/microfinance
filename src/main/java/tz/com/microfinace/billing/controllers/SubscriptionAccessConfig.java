package tz.com.microfinace.billing.controllers;

import afriSecurity.security.AuthDetailsExtractor;
import afriSecurity.security.UserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tz.com.microfinace.billing.services.Billing;
import tz.com.microfinace.common.SystemUserTypes;

import java.util.Set;
import java.util.UUID;

/**
 * A read-only institution (trial ended unconverted, or an invoice unpaid past its grace; BP-02): its staff can read
 * everything but change nothing. Signing in, their own password and MFA, and the billing pages stay open; customers,
 * public callbacks and the scheduled jobs are not affected, so money keeps coming in.
 */
@Configuration
@Slf4j
@RequiredArgsConstructor
public class SubscriptionAccessConfig implements WebMvcConfigurer {
    private static final Set<String> READS = Set.of("GET", "HEAD", "OPTIONS");

    private final AuthDetailsExtractor authDetailsExtractor;
    private final Billing billing;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.privacy.services.Residency residency;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
                if (READS.contains(request.getMethod())) return true;
                Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                if (auth == null || !(auth.getPrincipal() instanceof UserPrincipal) || !SystemUserTypes.isStaff(authDetailsExtractor.getType(auth))) return true;
                String company = authDetailsExtractor.getCompanyId(auth);
                if (company == null || company.isBlank() || "null".equals(company)) return true; // platform staff
                Billing.Standing s = billing.standing(UUID.fromString(company));
                if (!s.readOnly() && residency != null && residency.writesFrozen(UUID.fromString(company))) {
                    s = new Billing.Standing(Billing.State.READ_ONLY, "its data is being moved to another region; changes resume once the move switches over", null, java.util.List.of());
                }
                if (!s.readOnly()) return true;
                log.warn("Blocked {} {}: institution {} is read-only ({})", request.getMethod(), request.getRequestURI(), company, s.reason());
                response.setStatus(HttpStatus.PAYMENT_REQUIRED.value());
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                // Same envelope as afriUtils ApiResponseUtil errors (FORBIDDEN = 5006)
                response.getWriter().write("{\"status\":\"FAILED\",\"trxnId\":null,\"statusCode\":5006,\"message\":\"The institution's account is read-only: "
                        + s.reason().replace("\"", "'") + "\",\"data\":null}");
                return false;
            }
        }).addPathPatterns("/api/**").excludePathPatterns("/api/auth/**", "/api/users/change-password", "/api/profile/**", "/api/billing/**",
                "/api/public/**", "/api/customer/**", "/api/platform/**");
    }
}
