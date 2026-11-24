package tz.com.microfinace.audit.services;

import afriSecurity.annotations.Permission;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Tags each request with its business operation (the endpoint's permission code) for the change records it causes,
 * and records successful exports and statements, which change nothing but must still be audited.
 */
@Configuration
@RequiredArgsConstructor
public class AuditRequestInterceptor implements WebMvcConfigurer, HandlerInterceptor {
    private final AuditWriter auditWriter;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (handler instanceof HandlerMethod m) {
            Permission p = m.getMethodAnnotation(Permission.class);
            request.setAttribute(AuditContext.OPERATION, p != null ? p.code() : m.getBeanType().getSimpleName() + "." + m.getMethod().getName());
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        if (ex == null && response.getStatus() < 300 && "GET".equals(request.getMethod()) && isExport(request.getRequestURI())) {
            String query = request.getQueryString();
            auditWriter.write(new AuditWriter.Entry(null, "EXPORT", "Export", request.getRequestURI(), null,
                    query == null ? null : "{\"query\":" + tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(query) + "}"));
        }
    }

    static boolean isExport(String uri) {
        return uri.endsWith("/export") || uri.endsWith("/statement") || uri.contains("/statement/") || uri.contains("/exports/")
                || uri.endsWith("/pii"); // unmasked personal data: read, not changed, but watched for mass access (BP-39)
    }
}
