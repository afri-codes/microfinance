package tz.com.microfinace.auth.services;

import afriSecurity.security.AuthDetailsExtractor;
import afriSecurity.security.UserPrincipal;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tz.com.microfinace.audit.services.AuditWriter;
import tz.com.microfinace.auth.entities.StepUpGrant;
import tz.com.microfinace.auth.entities.User;
import tz.com.microfinace.auth.repositories.StepUpGrantRepository;
import tz.com.microfinace.auth.repositories.UserRepository;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Step-up re-authentication (BP-04 controls, BP-52 staff authentication). A signed-in user proves again who they are
 * with their password or authenticator code and receives a short-lived token; endpoints marked
 * {@link RequiresStepUp} refuse calls without a current one, so a stolen session alone cannot approve a disbursement,
 * reverse a payment or export data. Each grant and each refusal is audited.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class StepUpService implements WebMvcConfigurer {
    public static final String HEADER = "X-Step-Up";

    private final StepUpGrantRepository grantRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final MfaService mfaService;
    private final AuditWriter auditWriter;
    private final AuthDetailsExtractor authDetailsExtractor;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private Passkeys passkeys;
    @Value("${security.step-up.minutes:5}")
    private int minutes = 5;

    public record StepUpRequest(String password, String code) {
    }

    public record Grant(String token, LocalDateTime expiresAt) {
    }

    @Transactional(noRollbackFor = AfriException.class)
    public Grant stepUp(StepUpRequest r, AuthContext ctx) {
        User user = userRepository.findById(ctx.userId()).orElseThrow(() -> new AfriException("Unknown user", ResponseEnum.AUTH_ERROR));
        String method;
        if (r != null && r.code() != null && r.code().trim().startsWith("{") && passkeys != null) {
            if (!passkeys.verifyAssertion(user.getId(), Passkeys.STEP_UP, r.code().trim())) refuse(user, "passkey not accepted");
            method = "PASSKEY";
        } else if (r != null && r.code() != null && !r.code().isBlank()) {
            if (!mfaService.checkAuthenticatorCode(user.getId(), r.code())) refuse(user, "wrong authenticator code");
            method = "TOTP";
        } else if (r != null && r.password() != null && user.getPassword() != null && passwordEncoder.matches(r.password(), user.getPassword())) {
            method = "PASSWORD";
        } else {
            refuse(user, "wrong password");
            return null;
        }
        String raw = SecureTokens.newToken();
        StepUpGrant g = new StepUpGrant();
        g.setUserId(user.getId());
        g.setTokenHash(SecureTokens.hash(raw));
        g.setExpiresAt(LocalDateTime.now().plusMinutes(minutes));
        g.setMethod(method);
        grantRepository.save(g);
        auditWriter.write(new AuditWriter.Entry(user.getTenantId(), "STEP_UP_GRANTED", "User", user.getId().toString(), null, method));
        return new Grant(raw, g.getExpiresAt());
    }

    private void refuse(User user, String why) {
        auditWriter.write(new AuditWriter.Entry(user.getTenantId(), "STEP_UP_REFUSED", "User", user.getId().toString(), null, why));
        throw new AfriException("Re-authentication failed: " + why, ResponseEnum.AUTH_ERROR);
    }

    /** True when the raw token belongs to this user and has not expired. */
    public boolean valid(String rawToken, UUID userId) {
        if (rawToken == null || rawToken.isBlank() || userId == null) return false;
        return grantRepository.findByTokenHash(SecureTokens.hash(rawToken.trim()))
                .filter(g -> g.getUserId().equals(userId) && g.getExpiresAt().isAfter(LocalDateTime.now())).isPresent();
    }

    @Scheduled(cron = "${security.step-up.cleanup-cron:0 23 * * * *}")
    @SchedulerLock(name = "stepUpCleanup", lockAtMostFor = "PT5M")
    @Transactional
    public void deleteExpired() {
        grantRepository.findAll().stream().filter(g -> g.getExpiresAt().isBefore(LocalDateTime.now().minusHours(1))).forEach(grantRepository::delete);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                if (!(handler instanceof HandlerMethod m) || !m.hasMethodAnnotation(RequiresStepUp.class)) return true;
                Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                UUID userId = auth != null && auth.getPrincipal() instanceof UserPrincipal ? authDetailsExtractor.getUserId(auth) : null;
                if (valid(request.getHeader(HEADER), userId)) return true;
                log.warn("STEP_UP_REQUIRED {} {} by {}", request.getMethod(), request.getRequestURI(), userId);
                throw new AfriException("This action needs you to confirm your password or authenticator code again (step-up)", ResponseEnum.FORBIDDEN);
            }
        });
    }
}
