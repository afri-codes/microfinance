package tz.com.microfinace.auth.users.entities;

import afriUtils.enums.UserCategory;
import afriUtils.enums.UserType;
import afristudio.common.BaseEntity;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.Where;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "users",
        uniqueConstraints = @UniqueConstraint(columnNames = {"email", "type"}))
@AllArgsConstructor
@NoArgsConstructor
@Getter
@Setter
@Where(clause = "deleted_at is null")
@Builder
public class User extends BaseEntity<UUID> {

    @Column(name = "first_name")
    private String firstName;
    @Column(name = "last_name")
    private String lastName;
    @Column(name = "middle_name")
    private String middleName;

    private String name;
    private String email;

    @Column(name = "mobile_number")
    private String mobileNumber;

    @Column(name = "last_login")
    private LocalDateTime lastLogin;
    @JsonIgnore
    @Column(name = "password_reset_token")
    private String passwordResetToken;
    @JsonIgnore
    private String password;

    @Column(name = "password_reset_token_exipiry")
    private LocalDateTime passwordResetTokenExpireDate;
    @Column(name = "is_locked", columnDefinition = "boolean default false")
    @Builder.Default
    private Boolean isLocked = false;

    @ManyToMany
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
    @Column(name = "profile_id")
    private String profileId;
//    1 active - 0 - inactive
    @Column(name="status", columnDefinition = "INTEGER DEFAULT 0")
    @Builder.Default
    private Integer status = 0;
    @JsonIgnore
    @Column(name = "activation_token")
    private String activationToken;

    @Column(name = "company_id")
    private UUID companyId;

    @Column(name = "client_id")
    private UUID clientId;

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

    // Pending email change: the new address is only applied once the code sent to it is confirmed
    @Column(name = "pending_email")
    private String pendingEmail;
    @JsonIgnore
    @Column(name = "email_change_code_hash")
    private String emailChangeCodeHash;
    @JsonIgnore
    @Column(name = "email_change_code_expiry")
    private LocalDateTime emailChangeCodeExpiry;
    @JsonIgnore
    @Column(name = "email_change_requested_at")
    private LocalDateTime emailChangeRequestedAt;
    @JsonIgnore
    @Column(name = "email_change_attempts")
    private Integer emailChangeAttempts;

}
