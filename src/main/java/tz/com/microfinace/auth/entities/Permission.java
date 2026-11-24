package tz.com.microfinace.auth.entities;

import tz.com.microfinace.audit.entities.NotAudited;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A permission code from an @Permission annotation. Synced at start-up from afriSecurity's permission_endpoints, so
 * every endpoint in the application has exactly one entry.
 */
@NotAudited
@Entity
@Table(name = "permissions")
@AllArgsConstructor
@NoArgsConstructor
@Getter
@Setter
@Builder
public class Permission {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", columnDefinition = "uuid DEFAULT gen_random_uuid()") // built into PostgreSQL 13+: no extension needed on a new database
    private UUID id;
    @Column(unique = true, nullable = false)
    private String code;
    private String name;
    private String description;
    @Column(name = "service_name")
    private String serviceName;
    private String url;
    @Column(name = "http_method", length = 10)
    private String httpMethod;
    @Enumerated(EnumType.STRING)
    @Column(name = "scope", nullable = false)
    @Builder.Default
    private PermissionScope scope = PermissionScope.TENANT;
    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
