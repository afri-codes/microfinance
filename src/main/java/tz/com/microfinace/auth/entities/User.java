package tz.com.microfinace.auth.entities;

import afriUtils.enums.UserCategory;
import afriUtils.enums.UserType;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A person who signs in. Belongs to one tenant (tenantId null = platform operator staff) and optionally one branch;
 * both travel in the access token as companyId / companyBranchId. Email is the username and is unique platform-wide.
 */
@Entity
@Table(name = "users")
@AllArgsConstructor
@NoArgsConstructor
@Getter
@Setter
@SQLRestriction("deleted_at is null")
@Builder
public class User extends BaseEntity<UUID> {
    @Column(name = "first_name")
    private String firstName;
    @Column(name = "last_name")
    private String lastName;
    @Column(name = "middle_name")
    private String middleName;
    private String name;
    @Column(nullable = false, unique = true)
    private String email;
    @Column(name = "mobile_number")
    private String mobileNumber;
    @Column(name = "tenant_id")
    private UUID tenantId;
    /** Preferred language for the token and messages (sw, en); the tenant's language when null. */
    @Column(length = 10)
    private String locale;
    /** Where this person may sign in from (BP-04 4b): comma-separated IPs or CIDR ranges; anywhere when null. */
    @Column(name = "allowed_ips", length = 500)
    private String allowedIps;
    /** When this person may sign in (BP-04 4b), e.g. "07:00-19:00" in the tenant's time zone; any time when null. */
    @Column(name = "login_hours", length = 20)
    private String loginHours;
    @Column(name = "branch_id")
    private UUID branchId;
    @Column(name = "last_login")
    private LocalDateTime lastLogin;
    @JsonIgnore
    private String password;
    @Column(name = "is_locked", columnDefinition = "boolean default false")
    @Builder.Default
    private Boolean isLocked = false;
    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(name = "user_role",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "role_id"))
    @Builder.Default
    private List<Role> roles = new ArrayList<>();
    @Enumerated(EnumType.STRING)
    private UserType type;
    @Enumerated(EnumType.STRING)
    private UserCategory category;
    @Column(name = "pass_change")
    @Builder.Default
    private Integer passChange = 0;
    @Column(name = "last_pass_change_at")
    private LocalDateTime lastPassChangeAt;
    /** 1 active, 0 not yet activated (no password set). */
    @Column(name = "status", columnDefinition = "INTEGER DEFAULT 0")
    @Builder.Default
    private Integer status = 0;
    /** Maker-checker on user creation (FR-IAM-04): only APPROVED users can activate and sign in. */
    @Enumerated(EnumType.STRING)
    @Column(name = "approval_status")
    @Builder.Default
    private ApprovalStatus approvalStatus = ApprovalStatus.APPROVED;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @JsonIgnore
    @Column(name = "activation_token")
    private String activationToken;
    @JsonIgnore
    @Column(name = "activation_code")
    private String activationCode;
    @Column(name = "activation_code_expiry")
    private LocalDateTime activationCodeExpiry;
    @Column(name = "activation_attempts", columnDefinition = "INTEGER DEFAULT 0")
    @Builder.Default
    private Integer activationAttempts = 0;
    @Column(name = "activation_locked", columnDefinition = "boolean default false")
    @Builder.Default
    private Boolean activationLocked = false;
    @Builder.Default
    private Boolean active = false;

    public boolean isPlatformUser() {
        return tenantId == null;
    }
}
