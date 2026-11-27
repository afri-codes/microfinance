package tz.com.microfinace.auth.services;

import tz.com.microfinace.customer.services.PhoneNumbers;
import tz.com.microfinace.tenant.services.TenantService;
import afriUtils.enums.ResponseEnum;
import afriUtils.enums.UserType;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.dto.AccessChangeDto;
import tz.com.microfinace.auth.dto.AccessChangeRequestResponse;
import tz.com.microfinace.auth.dto.UserDto;
import tz.com.microfinace.auth.dto.UserResponse;
import tz.com.microfinace.auth.entities.*;
import tz.com.microfinace.common.SystemUserTypes;
import tz.com.microfinace.auth.repositories.AccessChangeRequestRepository;
import tz.com.microfinace.auth.repositories.UserRepository;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;

import java.time.LocalDateTime;
import java.util.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.common.PlanAllowance planAllowance;

    private final UserRepository userRepository;
    private final AccessChangeRequestRepository accessChangeRequestRepository;
    private final AccessChangeService accessChangeService;
    private final RefreshTokenService refreshTokenService;
    private final AccountNotifier accountNotifier;
    private final OrgUnitDirectory orgUnitDirectory;
    private final MfaService mfaService;
    private final TenantService tenantService;
    private final ApplicationEventPublisher events;
    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private AuthInitializer authInitializer;

    @Override
    @Transactional(readOnly = true)
    public Page<UserResponse> getUsers(ApprovalStatus status, Pageable pageable, AuthContext ctx) {
        return userRepository.findInTenant(ctx.tenantId(), status, pageable).map(UserResponse::from);
    }

    @Override
    @Transactional(readOnly = true)
    public UserResponse getUser(UUID userId, AuthContext ctx) {
        return UserResponse.from(find(userId, ctx));
    }

    @Override
    @Transactional
    public UserResponse createUser(UserDto dto, AuthContext ctx) {
        String email = dto.getEmail().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new AfriException("User account already exists", ResponseEnum.VALIDATION_ERROR);
        }
        if (dto.getRoleIds() == null || dto.getRoleIds().isEmpty()) {
            throw new AfriException("At least one role must be provided", ResponseEnum.VALIDATION_ERROR);
        }
        if (!ctx.isPlatform() && planAllowance != null) planAllowance.requireRoom(ctx.tenantId(), tz.com.microfinace.common.PlanAllowance.Resource.USERS, 1); // BP-02
        checkBranch(dto.getBranchId(), ctx);
        User user = User.builder()
                .firstName(dto.getFirstName())
                .middleName(dto.getMiddleName())
                .lastName(dto.getLastName())
                .name(fullName(dto))
                .email(email)
                .mobileNumber(mobile(dto.getMobileNumber(), ctx.tenantId()))
                .tenantId(ctx.tenantId())
                .branchId(dto.getBranchId())
                // Platform operator staff are SUPER_ADMIN; an institution's staff are ADMIN
                .type(ctx.isPlatform() ? UserType.SUPER_ADMIN : UserType.ADMIN)
                .approvalStatus(ApprovalStatus.PENDING_APPROVAL)
                .status(0)
                .build();
        user.setCreatedBy(ctx.userId());
        user = userRepository.save(user);
        // Initial roles are validated now and approved together with the user
        accessChangeService.open(AccessChangeType.USER_ROLES, user.getId(), dto.getRoleIds(), "Initial roles", ctx);
        log.info("User {} created by {} (pending approval)", user.getId(), ctx.userId());
        return UserResponse.from(user);
    }

    @Override
    @Transactional
    public UserResponse approveUser(UUID userId, String comment, AuthContext ctx) {
        User user = find(userId, ctx);
        if (user.getApprovalStatus() != ApprovalStatus.PENDING_APPROVAL) {
            throw new AfriException("User is " + user.getApprovalStatus() + ", not waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        AccessChangeRequest.requireDifferent(user.getCreatedBy(), ctx.userId());
        LocalDateTime now = LocalDateTime.now();
        user.setApprovalStatus(ApprovalStatus.APPROVED);
        user.setApprovedBy(ctx.userId());
        user.setApprovedAt(now);
        accessChangeRequestRepository.findFirstByChangeTypeAndTargetIdAndStatus(AccessChangeType.USER_ROLES, userId, ApprovalStatus.PENDING_APPROVAL)
                .ifPresent(initialRoles -> accessChangeService.decide(initialRoles, true, comment, ctx));

        String rawToken = SecureTokens.newToken();
        String code = SecureTokens.newCode();
        prepareActivation(user, rawToken, code);
        userRepository.save(user);
        accountNotifier.sendActivation(user, rawToken, code);
        log.info("User {} approved by {}", userId, ctx.userId());
        return UserResponse.from(user);
    }

    @Override
    @Transactional
    public UserResponse rejectUser(UUID userId, String comment, AuthContext ctx) {
        User user = find(userId, ctx);
        if (user.getApprovalStatus() != ApprovalStatus.PENDING_APPROVAL) {
            throw new AfriException("User is " + user.getApprovalStatus() + ", not waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        AccessChangeRequest.requireDifferent(user.getCreatedBy(), ctx.userId());
        user.setApprovalStatus(ApprovalStatus.REJECTED);
        accessChangeRequestRepository.findFirstByChangeTypeAndTargetIdAndStatus(AccessChangeType.USER_ROLES, userId, ApprovalStatus.PENDING_APPROVAL)
                .ifPresent(initialRoles -> accessChangeService.decide(initialRoles, false, comment, ctx));
        log.info("User {} rejected by {}", userId, ctx.userId());
        return UserResponse.from(userRepository.save(user));
    }

    @Override
    @Transactional
    public UserResponse updateUser(UUID userId, UserDto dto, AuthContext ctx) {
        User user = find(userId, ctx);
        if (!Objects.equals(dto.getBranchId(), user.getBranchId())) {
            checkBranch(dto.getBranchId(), ctx);
        }
        user.setFirstName(dto.getFirstName());
        user.setMiddleName(dto.getMiddleName());
        user.setLastName(dto.getLastName());
        user.setName(fullName(dto));
        user.setMobileNumber(mobile(dto.getMobileNumber(), user.getTenantId()));
        user.setBranchId(dto.getBranchId());
        user.setUpdatedBy(ctx.userId());
        return UserResponse.from(userRepository.save(user));
    }

    @Override
    @Transactional
    public UserResponse lockUser(UUID userId, AuthContext ctx) {
        requireNotSelf(userId, ctx, "lock");
        User user = find(userId, ctx);
        user.setIsLocked(true);
        user.setUpdatedBy(ctx.userId());
        refreshTokenService.revokeAllForUser(userId, "ACCOUNT_LOCKED");
        events.publishEvent(new UserAccessEvent(UserAccessEvent.Type.USER_ACCESS_REVOKED, user.getTenantId(), userId, user.getEmail(), "ACCOUNT_LOCKED"));
        log.info("User {} locked by {}", userId, ctx.userId());
        return UserResponse.from(userRepository.save(user));
    }

    @Override
    @Transactional
    public UserResponse unlockUser(UUID userId, AuthContext ctx) {
        User user = find(userId, ctx);
        user.setIsLocked(false);
        user.setUpdatedBy(ctx.userId());
        log.info("User {} unlocked by {}", userId, ctx.userId());
        return UserResponse.from(userRepository.save(user));
    }

    @Override
    @Transactional
    public UserResponse setAccessRestrictions(UUID userId, String allowedIps, String loginHours, String locale, AuthContext ctx) {
        AccessRestrictions.validate(allowedIps, loginHours);
        User user = find(userId, ctx);
        user.setAllowedIps(allowedIps == null || allowedIps.isBlank() ? null : allowedIps.trim());
        user.setLoginHours(loginHours == null || loginHours.isBlank() ? null : loginHours.trim());
        if (locale != null) user.setLocale(locale.isBlank() ? null : locale.trim().toLowerCase(java.util.Locale.ROOT));
        user.setUpdatedBy(ctx.userId());
        log.info("Access restrictions of user {} set by {}: ips={}, hours={}", userId, ctx.userId(), user.getAllowedIps(), user.getLoginHours());
        return UserResponse.from(userRepository.save(user));
    }

    @Override
    @Transactional
    public UserResponse resetMfa(UUID userId, AuthContext ctx) {
        requireNotSelf(userId, ctx, "reset the MFA of");
        User user = find(userId, ctx);
        mfaService.reset(user.getId());
        log.info("MFA of user {} reset by {}", userId, ctx.userId());
        return UserResponse.from(user);
    }

    @Override
    @Transactional
    public UserResponse deleteUser(UUID userId, AuthContext ctx) {
        requireNotSelf(userId, ctx, "delete");
        User user = find(userId, ctx);
        user.setDeletedAt(LocalDateTime.now());
        user.setUpdatedBy(ctx.userId());
        refreshTokenService.revokeAllForUser(userId, "ACCOUNT_DELETED");
        events.publishEvent(new UserAccessEvent(UserAccessEvent.Type.USER_ACCESS_REVOKED, user.getTenantId(), userId, user.getEmail(), "ACCOUNT_DELETED"));
        log.info("User {} deleted by {}", userId, ctx.userId());
        return UserResponse.from(userRepository.save(user));
    }

    @Override
    @Transactional
    public AccessChangeRequestResponse requestRoleChange(UUID userId, AccessChangeDto dto, AuthContext ctx) {
        User user = find(userId, ctx);
        if (user.getApprovalStatus() != ApprovalStatus.APPROVED) {
            throw new AfriException("Roles of a user who is " + user.getApprovalStatus() + " cannot be changed", ResponseEnum.VALIDATION_ERROR);
        }
        return AccessChangeRequestResponse.from(
                accessChangeService.open(AccessChangeType.USER_ROLES, userId, dto.getIds(), dto.getReason(), ctx));
    }

    /** Stores only hashes of the activation token; the raw values go to the user once. */
    static void prepareActivation(User user, String rawToken, String code) {
        user.setActivationToken(SecureTokens.hash(rawToken));
        user.setActivationCode(SecureTokens.hash(code));
        user.setActivationCodeExpiry(LocalDateTime.now().plusHours(24));
        user.setActivationAttempts(0);
        user.setActivationLocked(false);
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.Optional<UUID> staffIdByEmail(UUID tenantId, String email) {
        return userRepository.findByEmailIgnoreCase(email == null ? "" : email.trim())
                .filter(u -> tenantId.equals(u.getTenantId()) && u.getApprovalStatus() == ApprovalStatus.APPROVED
                        && SystemUserTypes.isStaff(u.getType() == null ? null : u.getType().name()))
                .map(User::getId);
    }

    @Override
    @Transactional
    public void assignBranch(UUID tenantId, UUID userId, UUID branchId, UUID actorId) {
        User user = userRepository.findInTenant(userId, tenantId)
                .orElseThrow(() -> new AfriException("User not found", ResponseEnum.NOT_FOUND));
        user.setBranchId(branchId);
        user.setUpdatedBy(actorId);
        userRepository.save(user);
    }

    /** A user's branch is an active branch or service centre of their own institution; platform staff have none. */
    private void checkBranch(UUID branchId, AuthContext ctx) {
        if (branchId == null) {
            return;
        }
        if (ctx.isPlatform()) {
            throw new AfriException("Platform staff do not belong to a branch", ResponseEnum.VALIDATION_ERROR);
        }
        orgUnitDirectory.requireOperatingUnit(ctx.tenantId(), branchId);
    }

    private User find(UUID userId, AuthContext ctx) {
        // Users of another tenant are reported as not found, not forbidden, so their existence is not revealed
        return userRepository.findInTenant(userId, ctx.tenantId())
                .orElseThrow(() -> new AfriException("User not found", ResponseEnum.NOT_FOUND));
    }

    private static void requireNotSelf(UUID userId, AuthContext ctx, String action) {
        if (Objects.equals(userId, ctx.userId())) {
            throw new AfriException("You cannot " + action + " your own account", ResponseEnum.FORBIDDEN);
        }
    }

    private static String fullName(UserDto dto) {
        return String.join(" ", java.util.stream.Stream.of(dto.getFirstName(), dto.getMiddleName(), dto.getLastName())
                .filter(s -> s != null && !s.isBlank()).toList());
    }

    /** Staff numbers in the institution's international format, like members' (sign-in codes go to them). */
    private String mobile(String raw, UUID tenantId) {
        return tenantId == null ? raw : PhoneNumbers.normalize(raw, tenantService.getTenant(tenantId).getCountryCode());
    }

    @Override
    @Transactional
    public UUID ensureCustomerUser(UUID tenantId, UUID customerId, String name, String phone) {
        String email = ("c-" + customerId + "@customers.invalid").toLowerCase(java.util.Locale.ROOT);
        return userRepository.findByEmailIgnoreCase(email).map(User::getId).orElseGet(() -> {
            User u = new User();
            u.setTenantId(tenantId);
            u.setEmail(email);
            u.setName(name);
            u.setFirstName(name);
            u.setLastName(".");
            u.setMobileNumber(phone);
            u.setType(tz.com.microfinace.common.SystemUserTypes.CUSTOMER);
            u.setActive(true);
            u.setStatus(1);
            u.setApprovalStatus(tz.com.microfinace.auth.entities.ApprovalStatus.APPROVED);
            return userRepository.save(u).getId();
        });
    }


    /**
     * Seeds the platform's super administrators with every permission (run by the DataSeeder at start-up): syncs the
     * endpoint permissions, gives the built-in PLATFORM_ADMIN role all of them (and each institution's TENANT_ADMIN every
     * institution permission), and, while the platform has no staff yet, creates the super administrators named in
     * BOOTSTRAP_ADMIN_EMAILS with BOOTSTRAP_ADMIN_PASSWORD. No email or password is built into the code.
     */
    @Override
    public void initilizeUserData() {
        authInitializer.initialize();
    }

}
