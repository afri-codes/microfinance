package tz.com.microfinace.auth.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import tz.com.microfinace.auth.AuthTokenProperties;
import tz.com.microfinace.auth.entities.RefreshToken;
import tz.com.microfinace.auth.repositories.RefreshTokenRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/** Issues, rotates and revokes refresh tokens. Raw tokens are returned to the client once and never stored. */
@Service
@RequiredArgsConstructor
@Slf4j
public class RefreshTokenService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String INVALID = "Your session has expired, please sign in again";

    private final RefreshTokenRepository repository;
    private final AuthTokenProperties properties;

    public record Issued(String rawToken, LocalDateTime expiresAt, UUID userId) {
    }

    /** New login: starts a new token family. */
    @Transactional
    public Issued issueForLogin(UUID userId) {
        return issue(userId, UUID.randomUUID());
    }

    /**
     * Exchanges a refresh token for a new one (rotation). Reusing an already-rotated token outside the grace
     * window means it may have been stolen, so the whole family (that login) is revoked.
     */
    @Transactional(noRollbackFor = AfriException.class) // keep the revocation when rejecting a reused token
    public Issued rotate(String rawToken) {
        RefreshToken current = repository.findByTokenHashForUpdate(hash(rawToken))
                .orElseThrow(() -> new AfriException(INVALID, ResponseEnum.AUTH_ERROR));
        LocalDateTime now = LocalDateTime.now();
        if (current.getRevokedAt() != null) {
            boolean justRotated = "ROTATED".equals(current.getRevokeReason())
                    && current.getRevokedAt().plusSeconds(properties.getReuseGraceSeconds()).isAfter(now);
            if (!justRotated) {
                int revoked = repository.revokeFamily(current.getFamilyId(), now, "REUSE_DETECTED");
                log.warn("Refresh token reuse for user {}: revoked {} token(s) of that session", current.getUserId(), revoked);
            }
            throw new AfriException(INVALID, ResponseEnum.AUTH_ERROR);
        }
        if (current.getExpiresAt().isBefore(now)) {
            throw new AfriException(INVALID, ResponseEnum.AUTH_ERROR);
        }
        current.setRevokedAt(now);
        current.setRevokeReason("ROTATED");
        repository.save(current);
        return issue(current.getUserId(), current.getFamilyId());
    }

    /** Logout: ends this login only. Unknown tokens are ignored so the response reveals nothing. */
    @Transactional
    public void revokeSession(String rawToken) {
        repository.findByTokenHashForUpdate(hash(rawToken))
                .ifPresent(t -> repository.revokeFamily(t.getFamilyId(), LocalDateTime.now(), "LOGOUT"));
    }

    /** Signs the user out everywhere (password change/reset, lock, delete). Joins the caller's transaction. */
    @Transactional(propagation = Propagation.REQUIRED)
    public void revokeAllForUser(UUID userId, String reason) {
        int revoked = repository.revokeAllForUser(userId, LocalDateTime.now(), reason);
        if (revoked > 0) log.info("Revoked {} refresh token(s) for user {} ({})", revoked, userId, reason);
    }

    @Scheduled(cron = "${auth.tokens.cleanup-cron:0 15 3 * * *}")
    @SchedulerLock(name = "refreshTokenCleanup", lockAtMostFor = "PT10M")
    @Transactional
    public void deleteExpired() {
        int deleted = repository.deleteExpiredBefore(LocalDateTime.now().minusDays(1));
        if (deleted > 0) log.info("Deleted {} expired refresh token(s)", deleted);
    }

    private Issued issue(UUID userId, UUID familyId) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        LocalDateTime now = LocalDateTime.now();
        RefreshToken token = new RefreshToken();
        token.setTokenHash(hash(raw));
        token.setUserId(userId);
        token.setFamilyId(familyId);
        token.setCreatedAt(now);
        token.setExpiresAt(now.plusDays(properties.getRefreshTokenDays()));
        repository.save(token);
        return new Issued(raw, token.getExpiresAt(), userId);
    }

    static String hash(String raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
