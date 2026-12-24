package tz.com.microfinace.auth.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.entities.MfaChallenge;
import tz.com.microfinace.auth.entities.MfaMethod;
import tz.com.microfinace.auth.entities.User;
import tz.com.microfinace.auth.entities.UserMfa;
import tz.com.microfinace.auth.repositories.MfaChallengeRepository;
import tz.com.microfinace.auth.repositories.UserMfaRepository;
import tz.com.microfinace.auth.repositories.UserRepository;
import tz.com.microfinace.common.SystemUserTypes;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Staff multi-factor authentication (FR-IAM-01). After the password, staff prove a second factor: a code from their
 * authenticator app (TOTP), or a code by SMS when no app is set up, or a one-time recovery code. Staff without either
 * add an authenticator app at that sign-in. Customers sign in with their password only (their channels add OTPs).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MfaService {
    static final int MAX_ATTEMPTS = 5, MAX_SMS = 3, RECOVERY_CODES = 10;
    static final long CHALLENGE_MINUTES = 5, SMS_RESEND_SECONDS = 60;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String RECOVERY_ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789";

    private final UserMfaRepository mfaRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private Passkeys passkeys;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.keySecrets.services.SimSwapCheck simSwap;
    private final MfaChallengeRepository challengeRepository;
    private final UserRepository userRepository;
    private final AccountNotifier accountNotifier;
    private final RefreshTokenService refreshTokenService;

    @Value("${security.mfa.staff-required:true}")
    private boolean staffRequired;
    @Value("${security.mfa.issuer:Microfinance}")
    private String issuer;

    /** The second step handed to the client after a correct password. */
    public record Challenge(String token, MfaMethod method, LocalDateTime expiresAt, String setupSecret, String setupUri, String smsTo) {
    }

    /** Outcome of a code: the user it belongs to (when known), and on success any recovery codes to show once. */
    public record Verification(UUID userId, boolean ok, String error, MfaMethod method, List<String> recoveryCodes) {
    }

    public record Status(boolean required, boolean authenticatorApp, LocalDateTime enabledAt, int recoveryCodesLeft, boolean smsAvailable) {
    }

    public record Setup(String secret, String uri) {
    }

    public boolean required(User user) {
        return staffRequired && SystemUserTypes.isStaff(user.getType() == null ? null : user.getType().name());
    }

    @Transactional
    public Challenge start(User user, String ip) {
        challengeRepository.deleteOpenFor(user.getId());
        UserMfa mfa = mfaRepository.findByUserId(user.getId()).orElse(null);
        String raw = SecureTokens.newToken();
        MfaChallenge c = new MfaChallenge();
        c.setUserId(user.getId());
        c.setTokenHash(SecureTokens.hash(raw));
        c.setExpiresAt(LocalDateTime.now().plusMinutes(CHALLENGE_MINUTES));
        c.setIp(ip);
        String smsTo = null;
        if (mfa != null && mfa.isTotpEnabled()) {
            c.setMethod(MfaMethod.TOTP);
        } else if (smsPossible(user)) {
            c.setMethod(MfaMethod.SMS);
            smsTo = sendSms(c, user);
        } else {
            c.setMethod(MfaMethod.ENROLL);
            c.setEnrollSecret(user.getTenantId(), Totp.newSecret());
        }
        challengeRepository.save(c);
        return new Challenge(raw, c.getMethod(), c.getExpiresAt(), c.getEnrollSecret(),
                c.getEnrollSecret() == null ? null : Totp.uri(issuer, user.getEmail(), c.getEnrollSecret()), smsTo);
    }

    /** Sends (or re-sends) the code by SMS for this sign-in, switching it to SMS. */
    @Transactional
    public Challenge sms(String rawToken) {
        MfaChallenge c = open(rawToken);
        User user = userRepository.findById(c.getUserId()).orElseThrow(MfaService::expired);
        if (!smsPossible(user)) throw new AfriException("SMS codes are not available for this account", ResponseEnum.VALIDATION_ERROR);
        if (c.getMethod() == MfaMethod.ENROLL) throw new AfriException("Add an authenticator app to finish signing in", ResponseEnum.VALIDATION_ERROR);
        if (c.getSmsSends() >= MAX_SMS) throw new AfriException("Too many codes sent; sign in again later", ResponseEnum.VALIDATION_ERROR);
        if (c.getSmsSentAt() != null && c.getSmsSentAt().plusSeconds(SMS_RESEND_SECONDS).isAfter(LocalDateTime.now())) {
            throw new AfriException("Wait a minute before asking for another code", ResponseEnum.VALIDATION_ERROR);
        }
        c.setMethod(MfaMethod.SMS);
        String to = sendSms(c, user);
        challengeRepository.save(c);
        return new Challenge(rawToken, c.getMethod(), c.getExpiresAt(), null, null, to);
    }

    /** Checks a code against the sign-in's challenge. Wrong codes count; the fifth ends the challenge. */
    @Transactional(noRollbackFor = AfriException.class)
    public Verification verify(String rawToken, String code) {
        MfaChallenge c = challengeRepository.findByTokenHash(SecureTokens.hash(rawToken == null ? "" : rawToken)).orElse(null);
        if (c == null) return new Verification(null, false, "The sign-in has expired; sign in again", null, null);
        if (c.getUsedAt() != null || c.getExpiresAt().isBefore(LocalDateTime.now()) || c.getAttempts() >= MAX_ATTEMPTS) {
            return new Verification(c.getUserId(), false, "The sign-in has expired; sign in again", c.getMethod(), null);
        }
        String given = code == null ? "" : code.trim().replace(" ", "");
        UserMfa mfa = mfaRepository.findByUserId(c.getUserId()).orElse(null);
        List<String> recoveryCodes = null;
        MfaMethod used = c.getMethod();
        boolean ok;
        if (code != null && code.trim().startsWith("{") && passkeys != null) { // a passkey assertion (BP-52)
            ok = passkeys.verifyAssertion(c.getUserId(), Passkeys.MFA, code.trim());
            used = MfaMethod.PASSKEY;
        } else if (given.contains("-") && mfa != null) {
            ok = useRecoveryCode(mfa, given);
            used = MfaMethod.RECOVERY_CODE;
        } else {
            switch (c.getMethod()) {
                case TOTP -> ok = mfa != null && mfa.isTotpEnabled() && totp(mfa, mfa.getTotpSecret(), given);
                case SMS -> ok = c.getSmsCodeHash() != null && c.getSmsCodeHash().equals(SecureTokens.hash(given));
                case ENROLL -> {
                    UserMfa m = mfa != null ? mfa : newMfa(c.getUserId());
                    ok = totp(m, c.getEnrollSecret(), given);
                    if (ok) recoveryCodes = enable(m, c.getEnrollSecret());
                }
                default -> ok = false;
            }
        }
        if (!ok) {
            c.setAttempts(c.getAttempts() + 1);
            challengeRepository.save(c);
            int left = MAX_ATTEMPTS - c.getAttempts();
            return new Verification(c.getUserId(), false, left > 0 ? "The code is not right; " + left + " attempt(s) left"
                    : "The code is not right; sign in again", used, null);
        }
        c.setUsedAt(LocalDateTime.now());
        challengeRepository.save(c);
        return new Verification(c.getUserId(), true, null, used, recoveryCodes);
    }

    /** WebAuthn request options for completing this sign-in with a passkey instead of a code. */
    @Transactional
    public java.util.Map<String, Object> passkeyOptions(String rawToken) {
        if (passkeys == null) throw new AfriException("Passkeys are not available", ResponseEnum.VALIDATION_ERROR);
        return passkeys.assertionOptions(open(rawToken).getUserId(), Passkeys.MFA);
    }

    // ---------------------------------------------------------------- the user's own settings

    @Transactional(readOnly = true)
    public Status status(UUID userId) {
        User user = userRepository.findById(userId).orElseThrow(() -> new AfriException("User not found", ResponseEnum.NOT_FOUND));
        UserMfa mfa = mfaRepository.findByUserId(userId).orElse(null);
        return new Status(required(user), mfa != null && mfa.isTotpEnabled(), mfa == null ? null : mfa.getEnabledAt(),
                mfa == null ? 0 : hashes(mfa).size(), smsPossible(user));
    }

    /** Starts adding (or replacing) the authenticator app; the current one keeps working until the new one is confirmed. */
    @Transactional
    public Setup setup(UUID userId) {
        User user = userRepository.findById(userId).orElseThrow(() -> new AfriException("User not found", ResponseEnum.NOT_FOUND));
        UserMfa mfa = mfaRepository.findByUserId(userId).orElseGet(() -> newMfa(userId));
        mfa.setPendingSecret(Totp.newSecret());
        mfaRepository.save(mfa);
        return new Setup(mfa.getPendingSecret(), Totp.uri(issuer, user.getEmail(), mfa.getPendingSecret()));
    }

    /** Confirms the new app with its first code; returns fresh recovery codes (the old ones stop working). */
    @Transactional
    public List<String> confirm(UUID userId, String code) {
        UserMfa mfa = mfaRepository.findByUserId(userId).filter(m -> m.getPendingSecret() != null)
                .orElseThrow(() -> new AfriException("Start the authenticator setup first", ResponseEnum.VALIDATION_ERROR));
        if (!totp(mfa, mfa.getPendingSecret(), code == null ? "" : code.trim())) {
            throw new AfriException("The code is not right; check the time on the phone and try the next code", ResponseEnum.VALIDATION_ERROR);
        }
        String secret = mfa.getPendingSecret();
        mfa.setPendingSecret(null);
        List<String> codes = enable(mfa, secret);
        refreshTokenService.revokeAllForUser(userId, "authenticator app changed");
        return codes;
    }

    /** New recovery codes, proven with a current authenticator code. */
    @Transactional
    public List<String> newRecoveryCodes(UUID userId, String code) {
        UserMfa mfa = mfaRepository.findByUserId(userId).filter(UserMfa::isTotpEnabled)
                .orElseThrow(() -> new AfriException("Add an authenticator app first", ResponseEnum.VALIDATION_ERROR));
        if (!totp(mfa, mfa.getTotpSecret(), code == null ? "" : code.trim())) {
            throw new AfriException("The code is not right", ResponseEnum.VALIDATION_ERROR);
        }
        List<String> codes = recoveryCodes(mfa);
        mfaRepository.save(mfa);
        return codes;
    }

    /** Lost phone: an administrator removes the app; the user adds a new one at the next sign-in. Signs the user out. */
    @Transactional
    public void reset(UUID userId) {
        mfaRepository.findByUserId(userId).ifPresent(mfaRepository::delete);
        challengeRepository.deleteOpenFor(userId);
        refreshTokenService.revokeAllForUser(userId, "MFA reset by an administrator");
    }

    @Scheduled(cron = "${security.mfa.cleanup-cron:0 17 * * * *}")
    @SchedulerLock(name = "mfaCleanup", lockAtMostFor = "PT5M")
    @Transactional
    public void deleteExpired() {
        challengeRepository.deleteExpired(LocalDateTime.now().minusHours(1));
    }

    /** A current authenticator-app code of a user who has the app set up (step-up re-authentication, BP-04). */
    @Transactional
    public boolean checkAuthenticatorCode(UUID userId, String code) {
        UserMfa mfa = mfaRepository.findByUserId(userId).orElse(null);
        String given = code == null ? "" : code.trim().replace(" ", "");
        return mfa != null && mfa.isTotpEnabled() && totp(mfa, mfa.getTotpSecret(), given);
    }

    // ---------------------------------------------------------------- helpers

    private boolean totp(UserMfa mfa, String secret, String code) {
        if (secret == null) return false;
        long step = Totp.verify(secret, code, Instant.now(), mfa.getLastUsedStep());
        if (step < 0) return false;
        mfa.setLastUsedStep(step);
        mfaRepository.save(mfa);
        return true;
    }

    private List<String> enable(UserMfa mfa, String secret) {
        mfa.setTotpSecret(secret);
        mfa.setTotpEnabled(true);
        mfa.setEnabledAt(LocalDateTime.now());
        List<String> codes = recoveryCodes(mfa);
        mfaRepository.save(mfa);
        return codes;
    }

    private List<String> recoveryCodes(UserMfa mfa) {
        List<String> codes = new ArrayList<>();
        for (int i = 0; i < RECOVERY_CODES; i++) codes.add(randomPart() + "-" + randomPart());
        mfa.setRecoveryCodeHashes(String.join(",", codes.stream().map(SecureTokens::hash).toList()));
        return codes;
    }

    private boolean useRecoveryCode(UserMfa mfa, String code) {
        List<String> hashes = new ArrayList<>(hashes(mfa));
        if (!hashes.remove(SecureTokens.hash(code.toLowerCase(Locale.ROOT)))) return false;
        mfa.setRecoveryCodeHashes(String.join(",", hashes));
        mfaRepository.save(mfa);
        log.warn("User {} signed in with a recovery code; {} left", mfa.getUserId(), hashes.size());
        return true;
    }

    private static List<String> hashes(UserMfa mfa) {
        return mfa.getRecoveryCodeHashes() == null || mfa.getRecoveryCodeHashes().isBlank() ? List.of()
                : Arrays.asList(mfa.getRecoveryCodeHashes().split(","));
    }

    private UserMfa newMfa(UUID userId) {
        User user = userRepository.findById(userId).orElseThrow(MfaService::expired);
        UserMfa m = new UserMfa(userId, user.getTenantId());
        m.setCreatedBy(userId);
        return m;
    }

    private String sendSms(MfaChallenge c, User user) {
        String code = SecureTokens.newCode();
        c.setSmsCodeHash(SecureTokens.hash(code));
        c.setSmsSentAt(LocalDateTime.now());
        c.setSmsSends(c.getSmsSends() + 1);
        accountNotifier.sendMfaCode(user, code);
        String digits = user.getMobileNumber().replaceAll("[^0-9]", "");
        return digits.length() <= 4 ? "****" : "*".repeat(digits.length() - 3) + digits.substring(digits.length() - 3);
    }

    private boolean smsPossible(User user) {
        return accountNotifier.smsConfigured() && user.getMobileNumber() != null && !user.getMobileNumber().isBlank()
                && (simSwap == null || !simSwap.recentlySwapped(user.getMobileNumber())); // a swapped SIM gets no codes (BP-52)
    }

    private MfaChallenge open(String rawToken) {
        MfaChallenge c = challengeRepository.findByTokenHash(SecureTokens.hash(rawToken == null ? "" : rawToken)).orElseThrow(MfaService::expired);
        if (c.getUsedAt() != null || c.getExpiresAt().isBefore(LocalDateTime.now()) || c.getAttempts() >= MAX_ATTEMPTS) throw expired();
        return c;
    }

    private static AfriException expired() {
        return new AfriException("The sign-in has expired; sign in again", ResponseEnum.AUTH_ERROR);
    }

    private static String randomPart() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 5; i++) s.append(RECOVERY_ALPHABET.charAt(RANDOM.nextInt(RECOVERY_ALPHABET.length())));
        return s.toString();
    }
}
