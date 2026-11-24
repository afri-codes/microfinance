package tz.com.microfinace.common.configs;

import afriSecurity.security.AuthDetailsExtractor;
import tz.com.microfinace.common.SystemUserTypes;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Separates customer and staff APIs by the token's user type (see {@link SystemUserTypes}). Enforced independently of
 * security.authorization.check, which is currently off and would otherwise let any logged-in
 * user reach any endpoint.
 */
@Configuration
@RequiredArgsConstructor
@Slf4j
public class UserTypeAccessConfig implements WebMvcConfigurer {
    private static final String[] CUSTOMER_ONLY = {"/api/customer/**"};
    // Any of the three AfriStudio account types
    private static final String[] ANY_ACCOUNT = {"/api/profile/**"};
    private static final String[] STAFF_ONLY = {
            "/api/users/**", "/api/roles/**", "/api/permissions/**", "/api/access-change-requests/**", "/api/access-reviews/**",
            "/api/org-units/**", "/api/staff-profiles/**", "/api/field-assignments/**", "/api/committees/**",
            "/api/products/**", "/api/product-policy/**",
            "/api/gl-accounts/**", "/api/journals/**", "/api/fiscal-periods/**", "/api/accounting-reports/**",
            "/api/savings-accounts/**", "/api/savings-transactions/**", "/api/savings-settings/**", "/api/savings-unclaimed/**",
            "/api/vaults/**", "/api/tills/**", "/api/till-sessions/**", "/api/cash-movements/**", "/api/cash/**",
            "/api/loan-applications/**", "/api/loan-offers/**", "/api/loans/**", "/api/loan-transactions/**", "/api/loan-settings/**",
            "/api/eod/**", "/api/notifications/**", "/api/payments/**", "/api/reports/**", "/api/audit/**", "/api/migrations/**", "/api/integration-secrets/**", "/api/privacy/**", "/api/fx-rates/**", "/api/fx-settings/**", "/api/fx-revaluation/**", "/api/ecl/**", "/api/aml/**", "/api/responsible-lending/**", "/api/incident-notices/**", "/api/incident-reports/**", "/api/trust/**", "/api/release-notes/**", "/api/assessments/**", "/api/scoring/**", "/api/delinquency/**", "/api/loan-servicing/**", "/api/groups/**", "/api/group-meetings/**", "/api/group-loans/**", "/api/field/**", "/api/agents/**", "/api/customer-complaints/**", "/api/payment-rail/**", "/api/payment-orders/**", "/api/models/**", "/api/model-tasks/**", "/api/tax/**", "/api/group-finance/**", "/api/fraud/**", "/api/regulatory/**", "/api/social/**", "/api/localisation/**", "/api/credit-lines/**", "/api/value-chain/**", "/api/supplier-register", "/api/islamic/**", "/api/bnpl/**", "/api/remittances/**", "/api/cards/**", "/api/insurance/**", "/api/payroll/**", "/api/legal-recovery/**", "/api/service-desk/**", "/api/leads/**", "/api/collateral/**", "/api/billing/**", "/api/branch-transfers/**",
            "/api/platform/**"
    };
    // Acts only on the caller's own account, so customers keep it
    private static final String[] STAFF_ONLY_EXCEPTIONS = {"/api/users/change-password"};

    private final AuthDetailsExtractor authDetailsExtractor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new TypeInterceptor(Audience.CUSTOMER)).addPathPatterns(CUSTOMER_ONLY);
        registry.addInterceptor(new TypeInterceptor(Audience.STAFF)).addPathPatterns(STAFF_ONLY).excludePathPatterns(STAFF_ONLY_EXCEPTIONS);
        registry.addInterceptor(new TypeInterceptor(Audience.ANY)).addPathPatterns(ANY_ACCOUNT);
    }

    private enum Audience {
        CUSTOMER("Only customer accounts can use this feature"),
        STAFF("Only staff accounts can access this resource"),
        ANY("This account type is not supported");

        private final String deniedMessage;

        Audience(String deniedMessage) {
            this.deniedMessage = deniedMessage;
        }
    }

    @RequiredArgsConstructor
    private class TypeInterceptor implements HandlerInterceptor {
        private final Audience audience;

        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
            if ("OPTIONS".equals(request.getMethod())) return true;
            var authentication = SecurityContextHolder.getContext().getAuthentication();
            String type = authentication == null ? null : authDetailsExtractor.getType(authentication);
            boolean allowed = switch (audience) {
                case CUSTOMER -> SystemUserTypes.isCustomer(type);
                case STAFF -> SystemUserTypes.isStaff(type);
                case ANY -> SystemUserTypes.isCustomer(type) || SystemUserTypes.isStaff(type);
            };
            if (allowed) return true;

            log.warn("Blocked {} {} for user type {}", request.getMethod(), request.getRequestURI(), type);
            response.setStatus(HttpStatus.FORBIDDEN.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            // Same envelope as afriUtils ApiResponseUtil errors (FORBIDDEN = 5006)
            response.getWriter().write("{\"status\":\"FAILED\",\"trxnId\":null,\"statusCode\":5006,\"message\":\""
                    + audience.deniedMessage + "\",\"data\":null}");
            return false;
        }
    }
}
