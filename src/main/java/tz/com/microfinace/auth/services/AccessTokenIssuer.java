package tz.com.microfinace.auth.services;

import afriSecurity.security.JwtProperties;
import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Signs staff access tokens (BP-04 4b): sub, tenant, branch, roles, permissions and locale. The claims afriSecurity
 * reads (userId, permissions, type, category, companyId, companyBranchId) are the same as its JwtIssuer writes, with
 * the same key, so every service accepts these tokens; roles and locale are additional.
 */
@Component
@RequiredArgsConstructor
public class AccessTokenIssuer {
    private final JwtProperties properties;

    public record Claims(UUID userId, String email, String name, String type, String category, String tenantId, String branchId,
                         List<String> roles, List<String> permissions, String locale) {
    }

    public String issue(Claims c, Instant expireAt) {
        return JWT.create()
                .withSubject(String.valueOf(c.userId()))
                .withExpiresAt(expireAt)
                .withIssuedAt(Instant.now())
                .withClaim("email", c.email())
                .withClaim("name", c.name())
                .withClaim("userId", String.valueOf(c.userId()))
                .withClaim("permissions", c.permissions())
                .withClaim("roles", c.roles())
                .withClaim("type", c.type())
                .withClaim("category", c.category())
                .withClaim("companyId", c.tenantId())
                .withClaim("companyBranchId", c.branchId())
                .withClaim("tenantId", c.tenantId())
                .withClaim("branchId", c.branchId())
                .withClaim("locale", c.locale())
                .sign(Algorithm.HMAC256(properties.getSecretKey()));
    }
}
