package tz.com.microfinace.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tz.com.microfinace.auth.entities.ApprovalStatus;
import tz.com.microfinace.auth.entities.Role;
import tz.com.microfinace.auth.entities.User;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class UserResponse {
    private UUID id;
    private String name;
    private String firstName;
    private String middleName;
    private String lastName;
    private String email;
    private String mobileNumber;
    private String userType;
    private UUID tenantId;
    private UUID branchId;
    private List<String> roles;
    private ApprovalStatus approvalStatus;
    private boolean activated;
    private boolean locked;
    private LocalDateTime lastLogin;
    private UUID createdBy;
    private LocalDateTime createdAt;
    private UUID approvedBy;
    private LocalDateTime approvedAt;

    public static UserResponse from(User u) {
        return new UserResponse(u.getId(), u.getName(), u.getFirstName(), u.getMiddleName(), u.getLastName(), u.getEmail(),
                u.getMobileNumber(), u.getType() == null ? null : u.getType().name(), u.getTenantId(), u.getBranchId(),
                u.getRoles().stream().map(Role::getRoleName).sorted().toList(), u.getApprovalStatus(),
                Integer.valueOf(1).equals(u.getStatus()), Boolean.TRUE.equals(u.getIsLocked()), u.getLastLogin(),
                u.getCreatedBy(), u.getCreatedAt(), u.getApprovedBy(), u.getApprovedAt());
    }
}
