package tz.com.microfinace.auth.entities;

import tz.com.microfinace.audit.entities.NotAudited;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Failed sign-ins per username (FR-IAM-05). After the limit the account is locked for a while, longer each round:
 * 5, 10, 15 ... minutes.
 */
@NotAudited
@Entity
@Table(name = "login_attempts", indexes = @Index(name = "idx_login_attempts_user", columnList = "user_name"))
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class LoginAttempt {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(name = "user_name")
    private String userName;
    private Integer attempts;
    @Column(name = "lockout_until")
    private LocalDateTime lockoutUntil;
    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
    @Column(name = "ip", columnDefinition = "TEXT")
    private String ip;
    @Builder.Default
    private Integer round = 0;
}
