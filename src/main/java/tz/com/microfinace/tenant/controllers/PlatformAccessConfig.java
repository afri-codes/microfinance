package tz.com.microfinace.tenant.controllers;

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

/**
 * /api/platform/** is for the platform operator's staff only (users without a tenant in their token). Enforced here
 * independently of permission codes, so an institution's admin can never reach tenant management even while
 * security.authorization.check is off or a platform permission is granted by mistake.
 */
@Configuration
@Slf4j
@RequiredArgsConstructor
public class PlatformAccessConfig implements WebMvcConfigurer {
    private final AuthDetailsExtractor authDetailsExtractor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
                if ("OPTIONS".equals(request.getMethod())) return true;
                Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                boolean platformUser = auth != null && auth.getPrincipal() instanceof UserPrincipal
                        && isBlank(authDetailsExtractor.getCompanyId(auth));
                if (platformUser) return true;
                log.warn("Blocked {} {}: platform endpoint called by a non-platform user", request.getMethod(), request.getRequestURI());
                response.setStatus(HttpStatus.FORBIDDEN.value());
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                // Same envelope as afriUtils ApiResponseUtil errors (FORBIDDEN = 5006)
                response.getWriter().write("{\"status\":\"FAILED\",\"trxnId\":null,\"statusCode\":5006,"
                        + "\"message\":\"Only platform staff can use this resource\",\"data\":null}");
                return false;
            }
        }).addPathPatterns("/api/platform/**");
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank() || "null".equals(value);
    }
}
