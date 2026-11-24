package tz.com.microfinace.auth.users.entities;

import afristudio.common.BaseEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.Comment;
import org.hibernate.annotations.Where;

import java.util.Set;
import java.util.UUID;
@Entity
@Table(name = "roles")
@AllArgsConstructor
@NoArgsConstructor
@Getter
@Setter
@Where(clause = "deleted_at is null")
@Builder
public class Role extends BaseEntity<UUID> {
    @Column(name = "role_name",unique = true,nullable = false)
    private String roleName;
    private String description;
    private Integer status;
    @Comment("99 - Can not be changed/deleted")
    private Integer type;

    @ManyToMany(fetch = FetchType.EAGER, cascade = CascadeType.ALL)
    @JoinTable(
            name = "role_permission",
            joinColumns = @JoinColumn(name = "role_id"),
            inverseJoinColumns = @JoinColumn(name = "permission_id")
    )
    private Set<Permission> permissions;

}
