package tz.com.microfinace.auth.services;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import tz.com.microfinace.auth.dto.AccessChangeDto;
import tz.com.microfinace.auth.dto.AccessChangeRequestResponse;
import tz.com.microfinace.auth.dto.UserDto;
import tz.com.microfinace.auth.dto.UserResponse;
import tz.com.microfinace.auth.entities.ApprovalStatus;

import java.util.UUID;

/** Staff accounts of the caller's own tenant (platform staff for platform admins). */
public interface UserService {

    Page<UserResponse> getUsers(ApprovalStatus status, Pageable pageable, AuthContext ctx);

    UserResponse getUser(UUID userId, AuthContext ctx);

    /** Maker step (FR-IAM-04): the user and the requested roles wait for a different user's approval. */
    UserResponse createUser(UserDto dto, AuthContext ctx);

    /** Checker step: approves the user and the initial roles, then sends the activation link and code. */
    UserResponse approveUser(UUID userId, String comment, AuthContext ctx);

    UserResponse rejectUser(UUID userId, String comment, AuthContext ctx);

    /** Names, mobile number and branch. Roles change through {@link #requestRoleChange}. */
    UserResponse updateUser(UUID userId, UserDto dto, AuthContext ctx);

    /** Locks the account and ends all its sessions. */
    UserResponse lockUser(UUID userId, AuthContext ctx);

    UserResponse unlockUser(UUID userId, AuthContext ctx);

    /** Where and when the user may sign in, and their language (BP-04 4b); blank values remove a restriction. */
    UserResponse setAccessRestrictions(UUID userId, String allowedIps, String loginHours, String locale, AuthContext ctx);

    /** Lost phone: removes the user's authenticator app (they add a new one at the next sign-in) and signs them out. */
    UserResponse resetMfa(UUID userId, AuthContext ctx);

    UserResponse deleteUser(UUID userId, AuthContext ctx);

    /** Maker step for a role change; the user keeps the current roles until a different user approves. */
    AccessChangeRequestResponse requestRoleChange(UUID userId, AccessChangeDto dto, AuthContext ctx);

    /** For the fieldOps package: moves a user to another branch (staff transfer); takes effect at the next sign-in. */
    void assignBranch(UUID tenantId, UUID userId, UUID branchId, UUID actorId);

    /** An approved staff member of the institution with this email (data migration maps legacy officers by email). */
    java.util.Optional<UUID> staffIdByEmail(UUID tenantId, String email);

    /** The sign-in account of a customer of the institution (type CUSTOMER, no password: phone, OTP and PIN, BP-42); created on first use. */
    UUID ensureCustomerUser(UUID tenantId, UUID customerId, String name, String phone);

    /** Syncs permissions and built-in roles and creates the bootstrap super administrators (start-up, DataSeeder). */
    void initilizeUserData();
}
