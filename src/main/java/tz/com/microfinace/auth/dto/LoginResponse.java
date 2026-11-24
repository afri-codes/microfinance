package tz.com.microfinace.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class LoginResponse {
    private String accessToken;
    /** Access token expiry, with UTC offset so clients in any time zone read it correctly. */
    private OffsetDateTime expireAt;
    /** Seconds until the access token expires; renew before then with POST /api/auth/refresh. */
    private Long expiresIn;
    /** Opaque, single-use: each refresh returns a new one that replaces it. */
    private String refreshToken;
    private OffsetDateTime refreshTokenExpireAt;
    private String name;
    private String email;
    private String id;
    private List<String> permissions;
    private String userType;
    /** Institution the user works for; null for platform operator staff. */
    private String tenantId;
    private String branchId;
    private Integer passChange;
    private String category;
    /**
     * Staff sign-in second step (FR-IAM-01): when true no tokens are issued yet; send the code with mfaToken to
     * POST /api/auth/mfa/verify. mfaMethod says which code: TOTP (authenticator app), SMS, or ENROLL (scan
     * mfaSetupUri or type mfaSetupSecret into an authenticator app, then send its first code).
     */
    private Boolean mfaRequired;
    private String mfaToken;
    private String mfaMethod;
    private OffsetDateTime mfaExpiresAt;
    private String mfaSetupSecret;
    private String mfaSetupUri;
    /** Masked number the SMS code went to. */
    private String mfaSmsTo;
    /** Shown once, when an authenticator app is added: one-time codes for when the phone is lost. */
    private List<String> recoveryCodes;
}
