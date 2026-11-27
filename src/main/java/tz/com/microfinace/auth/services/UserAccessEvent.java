package tz.com.microfinace.auth.services;

import java.util.UUID;

/**
 * Security events of a staff account (BP-04): a completed sign-in, a lockout after failed attempts, and access removed
 * (account locked or deleted: the leaver). Listeners act on them, e.g. the field app revokes the leaver's devices.
 */
public record UserAccessEvent(Type type, UUID tenantId, UUID userId, String email, String detail) {
    public enum Type { USER_LOGIN_SUCCESS, USER_LOCKED, USER_ACCESS_REVOKED }
}
