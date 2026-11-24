package tz.com.microfinace.audit.services;

import afriSecurity.security.AuthDetailsExtractor;
import afriSecurity.security.UserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.UUID;

/**
 * Who and where for the record being written: the signed-in user and the request's IP, device and correlation ID,
 * or SYSTEM when no request is in progress (scheduled jobs, event listeners after commit).
 */
@Component
@RequiredArgsConstructor
public class AuditContext {
    /** Request attribute holding the handler's permission code, set by {@link AuditRequestInterceptor}. */
    static final String OPERATION = AuditContext.class.getName() + ".operation";
    private static final ThreadLocal<String> JOB = new ThreadLocal<>();

    private final AuthDetailsExtractor authDetailsExtractor;

    public record Caller(UUID actorId, UUID tenantId, String actorType, String operation, String ip, String device, String correlationId) {
    }

    /** Runs a job with its name as the operation of the records it writes. */
    public static void asJob(String name, Runnable work) {
        String previous = JOB.get();
        JOB.set(name);
        try {
            work.run();
        } finally {
            if (previous == null) JOB.remove(); else JOB.set(previous);
        }
    }

    /**
     * Wraps work for another thread (parallel end-of-day batches) so the records it writes name the same caller,
     * request and job as the thread that started it.
     */
    public static Runnable carry(Runnable work) {
        String job = JOB.get();
        SecurityContext security = SecurityContextHolder.getContext();
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        return () -> {
            SecurityContext previousSecurity = SecurityContextHolder.getContext();
            RequestAttributes previousRequest = RequestContextHolder.getRequestAttributes();
            SecurityContextHolder.setContext(security);
            RequestContextHolder.setRequestAttributes(request);
            try {
                if (job == null) work.run(); else asJob(job, work);
            } finally {
                SecurityContextHolder.setContext(previousSecurity);
                if (previousRequest == null) RequestContextHolder.resetRequestAttributes(); else RequestContextHolder.setRequestAttributes(previousRequest);
            }
        };
    }

    public Caller current() {
        HttpServletRequest request = request();
        UUID actorId = null, tenantId = null;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserPrincipal) {
            try {
                actorId = authDetailsExtractor.getUserId(auth);
                String company = authDetailsExtractor.getCompanyId(auth);
                tenantId = company == null || company.isBlank() || "null".equals(company) ? null : UUID.fromString(company);
            } catch (RuntimeException ignored) {
                // a malformed token never reaches a controller; record what is known
            }
        }
        String operation = JOB.get();
        if (operation == null && request != null && request.getAttribute(OPERATION) != null) operation = request.getAttribute(OPERATION).toString();
        if (request == null) return new Caller(actorId, tenantId, actorId != null ? "USER" : "SYSTEM", operation, null, null, null);
        return new Caller(actorId, tenantId, actorId != null ? "USER" : "ANONYMOUS", operation, ip(request),
                cut(request.getHeader("User-Agent"), 300), cut(request.getHeader("X-REQUEST-ID"), 100));
    }

    private static HttpServletRequest request() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a ? a.getRequest() : null;
    }

    private static String ip(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        return cut(forwarded != null && !forwarded.isBlank() ? forwarded.split(",")[0].trim() : request.getRemoteAddr(), 64);
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
