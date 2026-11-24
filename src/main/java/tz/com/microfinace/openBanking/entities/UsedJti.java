package tz.com.microfinace.openBanking.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** A client assertion or DPoP proof id already seen: a replay is refused until it would have expired anyway. */
@Getter
@Setter
@Entity
@Table(name = "ob_used_jti", uniqueConstraints = @UniqueConstraint(name = "uq_ob_jti", columnNames = "jti_key"))
public class UsedJti extends BaseEntity<UUID> {
    @Column(name = "jti_key", nullable = false, length = 200)
    private String jtiKey;
    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;
}
