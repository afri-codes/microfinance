package tz.com.microfinace.auth.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Comment;
import org.hibernate.annotations.SQLRestriction;
import tz.com.microfinace.common.BaseEntity;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** A named set of permissions inside one tenant (tenantId null = the platform operator). */
@Entity
@Table(name = "roles", uniqueConstraints = @UniqueConstraint(name = "uq_roles_tenant_name", columnNames = {"tenant_id", "role_name"}))
@AllArgsConstructor
@NoArgsConstructor
@Getter
@Setter
@SQLRestriction("deleted_at is null")
@Builder
public class Role extends BaseEntity<UUID> {
    /** Built-in role type: cannot be renamed, deleted or have its permissions edited by users. */
    public static final int SYSTEM = 99;
    public static final String PLATFORM_ADMIN = "PLATFORM_ADMIN";
    public static final String TENANT_ADMIN = "TENANT_ADMIN";

    @Column(name = "role_name", nullable = false)
    private String roleName;
    private String description;
    private Integer status;
    @Comment("99 - Can not be changed/deleted")
    private Integer type;
    @Column(name = "tenant_id")
    private UUID tenantId;
    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(
            name = "role_permission",
            joinColumns = @JoinColumn(name = "role_id"),
            inverseJoinColumns = @JoinColumn(name = "permission_id")
    )
    @Builder.Default
    private Set<Permission> permissions = new HashSet<>();

    public boolean isSystem() {
        return type != null && type == SYSTEM;
    }
}
