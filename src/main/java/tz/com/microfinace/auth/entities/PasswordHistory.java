package tz.com.microfinace.auth.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** A password a user had (its hash only), so a new one cannot repeat the last few (BP-04 4c). */
@Entity
@Table(name = "password_history", indexes = @Index(name = "ix_password_history_user", columnList = "user_id, created_at"))
@Getter
@Setter
@NoArgsConstructor
public class PasswordHistory extends BaseEntity<UUID> {
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Column(name = "password_hash", nullable = false, length = 200)
    private String passwordHash;
}
