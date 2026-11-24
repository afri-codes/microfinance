package tz.com.microfinace.auth.services;

import afriSecurity.security.AuthDetailsExtractor;
import afriSecurity.security.UserPrincipal;
import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import org.springframework.security.core.Authentication;

import java.util.UUID;

/**
 * Who is calling, from the access token: user, tenant (companyId; null for platform operator staff) and branch.
 * Every user, role and approval query is limited to {@link #tenantId()}, so one institution never sees another's.
 */
public record AuthContext(UUID userId, UUID tenantId, UUID branchId, String userType) {

    public static AuthContext of(Authentication authentication, AuthDetailsExtractor extractor) {
        UUID userId = authentication != null && authentication.getPrincipal() instanceof UserPrincipal
                ? extractor.getUserId(authentication) : null;
        if (userId == null) {
            throw new AfriException("Authentication is required", ResponseEnum.AUTH_ERROR);
        }
        return new AuthContext(userId, uuidOrNull(extractor.getCompanyId(authentication)),
                uuidOrNull(extractor.getCompanyBranchId(authentication)), extractor.getType(authentication));
    }

    public boolean isPlatform() {
        return tenantId == null;
    }

    private static UUID uuidOrNull(String value) {
        if (value == null || value.isBlank() || "null".equals(value)) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new AfriException("Invalid access token", ResponseEnum.AUTH_ERROR);
        }
    }
}
