package tz.com.microfinace.auth;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Token lifetimes (auth.tokens.*). */
@Configuration
@ConfigurationProperties(prefix = "auth.tokens")
@Getter
@Setter
public class AuthTokenProperties {
    /** Access token (JWT) lifetime. Short, because it cannot be revoked; clients renew it with the refresh token. */
    private long accessTokenMinutes = 15;
    /** Refresh token lifetime: how long a user stays signed in without activity. */
    private long refreshTokenDays = 7;
    /** A just-rotated refresh token presented again within this window is rejected without revoking the session (parallel tabs). */
    private long reuseGraceSeconds = 30;
}
