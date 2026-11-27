package tz.com.microfinace.auth.services;

import afriSecurity.security.dto.UserInfo;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.audit.services.AuditService;
import tz.com.microfinace.auth.AuthTokenProperties;
import tz.com.microfinace.auth.dto.*;
import tz.com.microfinace.auth.entities.*;
import tz.com.microfinace.auth.repositories.LoginAttemptRepository;
import tz.com.microfinace.auth.repositories.PasswordHistoryRepository;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import tz.com.microfinace.auth.repositories.PasswordResetTokenRepository;
import tz.com.microfinace.auth.repositories.UserRepository;
import tz.com.microfinace.tenant.entities.TenantStatus;
import tz.com.microfinace.tenant.services.TenantService;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Sign-in, token refresh, sign-out, password reset/change and account activation (FR-IAM-01, FR-IAM-05).
 * Error messages for unknown users and wrong passwords are identical so usernames cannot be probed.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class AuthenticationServiceImpl implements AuthenticationService {
    private static final String INVALID_CREDENTIALS = "Invalid username or password provided";
    private static final String SESSION_EXPIRED = "Your session has expired, please sign in again";
    private static final int ACTIVATION_CODE_ATTEMPTS = 3;

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final LoginAttemptRepository loginAttemptRepository;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokenService;
    private final AuthTokenProperties tokenProperties;
    private final AccountNotifier accountNotifier;
    private final TenantService tenantService;
    private final AuditService auditService;
    private final MfaService mfaService;
    private final PasswordHistoryRepository passwordHistoryRepository;
    private final AccessTokenIssuer accessTokenIssuer;
    private final ApplicationEventPublisher events;
    private final OrgUnitDirectory orgUnits;
    @Value("${auth.password.history:5}")
    private int passwordHistory = 5;

    @Value("${uaa.logingmaxattempts:5}")
    private int maxAttempts;
    @Value("${uaa.password.expiry-days:90}")
    private long passwordExpiryDays;

    @Override
    @Transactional(noRollbackFor = AfriException.class) // keep failed-attempt records when sign-in is refused
    public LoginResponse authenticate(LoginRequest loginRequest) {
        String email = StringUtils.trimToEmpty(loginRequest.getEmail()).toLowerCase(Locale.ROOT);
        User user = null;
        try {
            user = userRepository.findByEmailIgnoreCase(email).orElse(null);
            LoginResponse response = signIn(email, user, loginRequest);
            // With MFA the sign-in is complete (and audited) only once the code is verified
            if (!Boolean.TRUE.equals(response.getMfaRequired())) auditService.login(user.getTenantId(), user.getId(), email, true, null);
            return response;
        } catch (AfriException e) {
            // Every refused sign-in is audited (BP-41: failed logins are reviewed daily); the record survives the refusal
            auditService.login(user == null ? null : user.getTenantId(), user == null ? null : user.getId(), email, false, e.getMessage());
            throw e;
        }
    }

    private LoginResponse signIn(String email, User user, LoginRequest loginRequest) {
        preLoginChecks(email);
        if (user == null || user.getPassword() == null || !passwordEncoder.matches(loginRequest.getPassword(), user.getPassword())) {
            recordFailedAttempt(email, loginRequest.getIp());
            throw new AfriException(INVALID_CREDENTIALS, ResponseEnum.AUTH_ERROR);
        }
        // The password is right: say plainly why this account cannot sign in
        String blocked = blockedReason(user);
        if (blocked != null) {
            throw new AfriException(blocked, ResponseEnum.AUTH_ERROR);
        }
        if (isPasswordExpired(user)) {
            throw new AfriException("Your password has expired. Please reset it.", ResponseEnum.AUTH_ERROR);
        }
        AccessRestrictions.check(user.getAllowedIps(), user.getLoginHours(), loginRequest.getIp(), zone(user));
        if (mfaService.required(user)) {
            MfaService.Challenge c = mfaService.start(user, loginRequest.getIp());
            log.info("User {} passed the password step; {} code required", user.getId(), c.method());
            return LoginResponse.builder().mfaRequired(true).mfaToken(c.token()).mfaMethod(c.method().name())
                    .mfaExpiresAt(c.expiresAt().atZone(ZoneId.systemDefault()).toOffsetDateTime())
                    .mfaSetupSecret(c.setupSecret()).mfaSetupUri(c.setupUri()).mfaSmsTo(c.smsTo())
                    .name(user.getName()).email(user.getEmail()).id(user.getId().toString()).build();
        }
        return completeSignIn(user);
    }

    /** Last step of every sign-in: the failed-attempt count is cleared only here, so wrong MFA codes count towards lockout. */
    private LoginResponse completeSignIn(User user) {
        loginAttemptRepository.deleteByUserName(user.getEmail().toLowerCase(Locale.ROOT));
        user.setLastLogin(LocalDateTime.now());
        userRepository.save(user);
        log.info("User {} signed in", user.getId());
        events.publishEvent(new UserAccessEvent(UserAccessEvent.Type.USER_LOGIN_SUCCESS, user.getTenantId(), user.getId(), user.getEmail(), null));
        return buildLoginResponse(user, refreshTokenService.issueForLogin(user.getId()));
    }

    @Override
    @Transactional(noRollbackFor = AfriException.class) // keep wrong-code counts when refusing
    public LoginResponse verifyMfa(String mfaToken, String code, String ip) {
        MfaService.Verification v = mfaService.verify(mfaToken, code);
        User user = v.userId() == null ? null : userRepository.findById(v.userId()).orElse(null);
        String email = user == null ? "unknown" : user.getEmail().toLowerCase(Locale.ROOT);
        if (!v.ok()) {
            if (user != null) recordFailedAttempt(email, ip);
            auditService.login(user == null ? null : user.getTenantId(), v.userId(), email, false, "MFA: " + v.error());
            throw new AfriException(v.error(), ResponseEnum.AUTH_ERROR);
        }
        // The account may have been locked or suspended since the password step
        String blocked = blockedReason(user);
        if (blocked == null) {
            try {
                preLoginChecks(email);
            } catch (AfriException e) {
                blocked = e.getMessage();
            }
        }
        if (blocked == null) {
            try {
                AccessRestrictions.check(user.getAllowedIps(), user.getLoginHours(), ip, zone(user));
            } catch (AfriException e) {
                blocked = e.getMessage();
            }
        }
        if (blocked != null) {
            auditService.login(user.getTenantId(), user.getId(), email, false, blocked);
            throw new AfriException(blocked, ResponseEnum.AUTH_ERROR);
        }
        LoginResponse response = completeSignIn(user);
        response.setRecoveryCodes(v.recoveryCodes());
        auditService.login(user.getTenantId(), user.getId(), email, true, null);
        return response;
    }

    @Override
    public LoginResponse sendMfaSms(String mfaToken) {
        MfaService.Challenge c = mfaService.sms(mfaToken);
        return LoginResponse.builder().mfaRequired(true).mfaToken(c.token()).mfaMethod(c.method().name())
                .mfaExpiresAt(c.expiresAt().atZone(ZoneId.systemDefault()).toOffsetDateTime()).mfaSmsTo(c.smsTo()).build();
    }

    @Override
    @Transactional(noRollbackFor = AfriException.class) // keep the revocation when refusing
    public LoginResponse refresh(String refreshToken) {
        RefreshTokenService.Issued next = refreshTokenService.rotate(refreshToken);
        // Re-check the account on every refresh: a locked, deleted or suspended user must not stay signed in
        User user = userRepository.findById(next.userId()).orElse(null);
        String problem = user == null ? "account not found" : blockedReason(user);
        if (problem != null) {
            refreshTokenService.revokeAllForUser(next.userId(), "ACCOUNT_BLOCKED");
            log.warn("Refresh refused for user {}: {}", next.userId(), problem);
            throw new AfriException(SESSION_EXPIRED, ResponseEnum.AUTH_ERROR);
        }
        return buildLoginResponse(user, next);
    }

    @Override
    public void logout(String refreshToken) {
        refreshTokenService.revokeSession(refreshToken);
    }

    @Override
    @Transactional
    public void doForgetPassword(ForgotPasswordDto passwordRequest) {
        Optional<User> found = userRepository.findByEmailIgnoreCase(StringUtils.trimToEmpty(passwordRequest.getEmail()));
        if (found.isEmpty() || !Integer.valueOf(1).equals(found.get().getStatus())) {
            log.info("Password reset requested for an unknown or inactive account");
            return;
        }
        User user = found.get();
        passwordResetTokenRepository.deleteByUserId(user.getId()); // only the newest link works
        String rawToken = SecureTokens.newToken();
        PasswordResetToken resetToken = new PasswordResetToken();
        resetToken.setTokenHash(SecureTokens.hash(rawToken));
        resetToken.setUser(user);
        resetToken.setExpireAt(LocalDateTime.now().plusMinutes(30));
        passwordResetTokenRepository.save(resetToken);
        accountNotifier.sendPasswordReset(user, rawToken);
    }

    @Override
    @Transactional
    public void doResetPassword(PasswordChangeDto passwordChange) {
        PasswordResetToken token = Optional.ofNullable(passwordChange.getResetToken())
                .flatMap(raw -> passwordResetTokenRepository.findByTokenHash(SecureTokens.hash(raw)))
                .filter(t -> t.getExpireAt().isAfter(LocalDateTime.now()))
                .orElseThrow(() -> new AfriException("Invalid or expired password reset link", ResponseEnum.VALIDATION_ERROR));
        PasswordPolicy.require(passwordChange.getNewPassword());
        User user = token.getUser();
        setPassword(user, passwordChange.getNewPassword());
        userRepository.save(user);
        passwordResetTokenRepository.deleteByUserId(user.getId());
        loginAttemptRepository.deleteByUserName(user.getEmail());
        // Whoever knew the old password may hold a session: sign the account out everywhere
        refreshTokenService.revokeAllForUser(user.getId(), "PASSWORD_RESET");
    }

    @Override
    @Transactional
    public void doChangePassword(PasswordChangeDto passwordChange, UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AfriException("Password unchanged, user account not found", ResponseEnum.NO_RECORD));
        if (passwordChange.getOldPassword() == null || !passwordEncoder.matches(passwordChange.getOldPassword(), user.getPassword())) {
            throw new AfriException("Password unchanged, Invalid old password", ResponseEnum.FORBIDDEN);
        }
        PasswordPolicy.require(passwordChange.getNewPassword());
        if (passwordEncoder.matches(passwordChange.getNewPassword(), user.getPassword())) {
            throw new AfriException("The new password must be different from the current one", ResponseEnum.VALIDATION_ERROR);
        }
        setPassword(user, passwordChange.getNewPassword());
        userRepository.save(user);
        refreshTokenService.revokeAllForUser(user.getId(), "PASSWORD_CHANGED");
    }

    @Override
    @Transactional
    public void verifyAndActivateUserAccount(TokenVerificationDto dto) {
        User user = userRepository.findByActivationToken(SecureTokens.hash(dto.getToken()))
                .orElseThrow(() -> new AfriException("Invalid activation token", ResponseEnum.VALIDATION_ERROR));
        requireActivatable(user);
        if (user.getActivationCodeExpiry() == null || LocalDateTime.now().isAfter(user.getActivationCodeExpiry())) {
            throw new AfriException("Activation link expired. Please request a new one.", ResponseEnum.VALIDATION_ERROR);
        }
        activate(user, dto.getNewPassword());
    }

    @Override
    @Transactional(noRollbackFor = AfriException.class) // keep the attempt count when the code is wrong
    public void activateDeactivateUserAccount(UserCodeActivation dto) {
        User user = userRepository.findByEmailIgnoreCase(StringUtils.trimToEmpty(dto.getEmail()))
                .orElseThrow(() -> new AfriException("Could not find user with given email"));
        requireActivatable(user);
        if (Boolean.TRUE.equals(user.getActivationLocked())) {
            throw new AfriException("Too many failed attempts. Please request a new code.");
        }
        if (user.getActivationCode() == null || user.getActivationCodeExpiry() == null) {
            throw new AfriException("No activation code found.");
        }
        if (LocalDateTime.now().isAfter(user.getActivationCodeExpiry())) {
            throw new AfriException("Activation code expired.");
        }
        if (!user.getActivationCode().equals(SecureTokens.hash(StringUtils.trimToEmpty(dto.getCode())))) {
            int attempts = Objects.requireNonNullElse(user.getActivationAttempts(), 0) + 1;
            user.setActivationAttempts(attempts);
            if (attempts >= ACTIVATION_CODE_ATTEMPTS) {
                user.setActivationLocked(true);
            }
            userRepository.save(user);
            throw new AfriException("Invalid code. Attempt " + attempts + "/" + ACTIVATION_CODE_ATTEMPTS);
        }
        activate(user, dto.getNewPassword());
    }

    @Override
    @Transactional
    public void resendActivationCode(ResendCode resendCode) {
        User user = userRepository.findByEmailIgnoreCase(StringUtils.trimToEmpty(resendCode.getEmail()))
                .orElseThrow(() -> new AfriException("User not found"));
        requireActivatable(user);
        String rawToken = SecureTokens.newToken();
        String code = SecureTokens.newCode();
        UserServiceImpl.prepareActivation(user, rawToken, code);
        userRepository.save(user);
        accountNotifier.sendActivation(user, rawToken, code);
    }

    /** Lockout after repeated failures (FR-IAM-05): checked before the password so a locked account cannot be guessed. */
    void preLoginChecks(String email) {
        loginAttemptRepository.findFirstByUserNameOrderByCreatedAtDesc(email).ifPresent(attempt -> {
            LocalDateTime lockoutUntil = attempt.getLockoutUntil();
            if (lockoutUntil != null && lockoutUntil.isAfter(LocalDateTime.now())) {
                throw new AfriException("Account is temporarily locked until: "
                        + lockoutUntil.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")), ResponseEnum.AUTH_ERROR);
            }
        });
    }

    /** Each lockout round lasts 5 minutes longer than the previous one. */
    void recordFailedAttempt(String email, String ip) {
        LoginAttempt attempt = loginAttemptRepository.findFirstByUserNameOrderByCreatedAtDesc(email)
                .orElseGet(() -> LoginAttempt.builder().userName(email).attempts(0).round(0).build());
        if (attempt.getLockoutUntil() != null && attempt.getLockoutUntil().isBefore(LocalDateTime.now())) {
            // The previous lockout has passed: start counting again, one round later
            int previousRound = Objects.requireNonNullElse(attempt.getRound(), 0);
            loginAttemptRepository.deleteByUserName(email);
            attempt = LoginAttempt.builder().userName(email).attempts(0).round(previousRound + 1).build();
        }
        attempt.setAttempts(attempt.getAttempts() + 1);
        if (ip != null) {
            attempt.setIp(StringUtils.isBlank(attempt.getIp()) ? ip : attempt.getIp() + "," + ip);
        }
        if (attempt.getAttempts() >= maxAttempts) {
            attempt.setLockoutUntil(LocalDateTime.now().plusMinutes(5L + 5L * attempt.getRound()));
            log.warn("Sign-in for {} locked after {} failed attempts", email, attempt.getAttempts());
            String detail = attempt.getAttempts() + " failed attempts";
            userRepository.findByEmailIgnoreCase(email).ifPresent(u -> events.publishEvent(new UserAccessEvent(UserAccessEvent.Type.USER_LOCKED,
                    u.getTenantId(), u.getId(), u.getEmail(), detail)));
        }
        loginAttemptRepository.save(attempt);
    }

    /** Why an account with a correct password may not sign in, or null. */
    String blockedReason(User user) {
        if (Boolean.TRUE.equals(user.getIsLocked())) return "User account is locked";
        if (user.getApprovalStatus() != ApprovalStatus.APPROVED) return "User account is waiting for approval";
        if (!Integer.valueOf(1).equals(user.getStatus())) return "User account is not activated";
        if (user.getTenantId() != null) {
            TenantStatus status = tenantStatus(user.getTenantId());
            if (status != TenantStatus.ACTIVE) return "Your institution's account is " + status.name().toLowerCase(Locale.ROOT);
            if (user.getBranchId() != null) {
                try {
                    orgUnits.requireActiveUnit(user.getTenantId(), user.getBranchId());
                } catch (AfriException e) {
                    return "Your branch is not active";
                }
            }
        }
        return null;
    }

    private ZoneId zone(User user) {
        if (user.getTenantId() != null) {
            try {
                String tz = tenantService.getSettings(user.getTenantId()).getTimeZone();
                if (tz != null && !tz.isBlank()) return ZoneId.of(tz);
            } catch (RuntimeException ignored) {
                // no settings: the server's zone
            }
        }
        return ZoneId.systemDefault();
    }

    private String locale(User user) {
        if (user.getLocale() != null && !user.getLocale().isBlank()) return user.getLocale();
        if (user.getTenantId() != null) {
            try {
                return tenantService.getSettings(user.getTenantId()).getLocaleDefault();
            } catch (RuntimeException ignored) {
                // no settings
            }
        }
        return "en";
    }

    private TenantStatus tenantStatus(UUID tenantId) {
        try {
            return tenantService.getTenant(tenantId).getStatus();
        } catch (AfriException e) {
            return TenantStatus.TERMINATED;
        }
    }

    boolean isPasswordExpired(User user) {
        LocalDateTime lastChanged = user.getLastPassChangeAt();
        return lastChanged == null || ChronoUnit.DAYS.between(lastChanged, LocalDateTime.now()) > passwordExpiryDays;
    }

    private void requireActivatable(User user) {
        if (user.getApprovalStatus() != ApprovalStatus.APPROVED) {
            throw new AfriException("This account is waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        if (Integer.valueOf(1).equals(user.getStatus())) {
            throw new AfriException("Account already activated");
        }
    }

    private void activate(User user, String newPassword) {
        PasswordPolicy.require(newPassword);
        setPassword(user, newPassword);
        user.setStatus(1);
        user.setActive(true);
        user.setActivationToken(null);
        user.setActivationCode(null);
        user.setActivationCodeExpiry(null);
        user.setActivationAttempts(0);
        user.setActivationLocked(false);
        userRepository.save(user);
        log.info("User {} activated", user.getId());
    }

    /** Refuses a password used among the last {@code auth.password.history} ones (BP-04 4c), then records it. */
    private void setPassword(User user, String rawPassword) {
        if (user.getId() != null && passwordHistory > 0) {
            boolean reused = (user.getPassword() != null && passwordEncoder.matches(rawPassword, user.getPassword()))
                    || passwordHistoryRepository.findByUserIdOrderByCreatedAtDesc(user.getId(), PageRequest.of(0, passwordHistory)).stream()
                    .anyMatch(h -> passwordEncoder.matches(rawPassword, h.getPasswordHash()));
            if (reused) {
                throw new AfriException("Choose a password you have not used for your last " + passwordHistory + " passwords", ResponseEnum.VALIDATION_ERROR);
            }
        }
        user.setPassword(passwordEncoder.encode(rawPassword));
        if (user.getId() != null) {
            PasswordHistory h = new PasswordHistory();
            h.setUserId(user.getId());
            h.setPasswordHash(user.getPassword());
            passwordHistoryRepository.save(h);
        }
        user.setPassChange(Objects.requireNonNullElse(user.getPassChange(), 0) + 1);
        user.setLastPassChangeAt(LocalDateTime.now());
    }

    /** Access token (short-lived JWT, cannot be revoked) plus the refresh token that renews it. */
    private LoginResponse buildLoginResponse(User user, RefreshTokenService.Issued refresh) {
        Instant expireTime = Instant.now().plus(tokenProperties.getAccessTokenMinutes(), ChronoUnit.MINUTES);
        List<String> permissions = user.getRoles().stream()
                .flatMap(role -> role.getPermissions().stream())
                .map(Permission::getCode)
                .distinct()
                .sorted()
                .toList();
        String tenantId = user.getTenantId() == null ? null : user.getTenantId().toString();
        String branchId = user.getBranchId() == null ? null : user.getBranchId().toString();
        UserInfo userInfo = UserInfo.builder()
                .email(user.getEmail())
                .id(user.getId())
                .name(user.getName())
                .permissions(permissions)
                .category(user.getCategory() == null ? null : user.getCategory().name())
                .type(user.getType().name())
                .companyId(tenantId)
                .companyBranchId(branchId)
                .build();
        ZoneId zone = ZoneId.systemDefault();
        return LoginResponse.builder()
                .accessToken(accessTokenIssuer.issue(new AccessTokenIssuer.Claims(user.getId(), user.getEmail(), user.getName(), userInfo.getType(),
                        userInfo.getCategory(), tenantId, branchId, user.getRoles().stream().map(Role::getRoleName).filter(Objects::nonNull).sorted().toList(),
                        permissions, locale(user)), expireTime))
                .expireAt(OffsetDateTime.ofInstant(expireTime, zone))
                .expiresIn(tokenProperties.getAccessTokenMinutes() * 60)
                .refreshToken(refresh.rawToken())
                .refreshTokenExpireAt(refresh.expiresAt().atZone(zone).toOffsetDateTime())
                .name(user.getName())
                .email(user.getEmail())
                .id(user.getId().toString())
                .permissions(permissions)
                .userType(user.getType().name())
                .tenantId(tenantId)
                .branchId(branchId)
                .passChange(Objects.requireNonNullElse(user.getPassChange(), 0))
                .category(user.getCategory() == null ? null : user.getCategory().name())
                .build();
    }

    @Override
    @Transactional
    public LoginResponse signInCustomer(UUID userId) {
        User user = userRepository.findById(userId).orElseThrow(() -> new AfriException(INVALID_CREDENTIALS, ResponseEnum.AUTH_ERROR));
        if (!tz.com.microfinace.common.SystemUserTypes.isCustomer(user.getType().name())) throw new AfriException(INVALID_CREDENTIALS, ResponseEnum.AUTH_ERROR);
        String blocked = blockedReason(user);
        if (blocked != null) throw new AfriException(blocked, ResponseEnum.AUTH_ERROR);
        auditService.login(user.getTenantId(), user.getId(), user.getEmail(), true, null);
        return completeSignIn(user);
    }
}
