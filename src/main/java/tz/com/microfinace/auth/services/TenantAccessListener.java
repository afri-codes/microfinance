package tz.com.microfinace.auth.services;

import afriUtils.enums.UserType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import tz.com.microfinace.auth.entities.*;
import tz.com.microfinace.auth.repositories.PermissionRepository;
import tz.com.microfinace.auth.repositories.RoleRepository;
import tz.com.microfinace.auth.repositories.UserRepository;
import tz.com.microfinace.tenant.services.TenantLifecycleEvent;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * Reacts to the tenant package's lifecycle events, after the tenant change has committed:
 * activation creates the institution's TENANT_ADMIN role and an account for each listed administrator (or the contact person);
 * suspension ends every session of the institution's users.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class TenantAccessListener {
    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final UserRepository userRepository;
    private final RefreshTokenService refreshTokenService;
    private final AccountNotifier accountNotifier;

    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onTenantEvent(TenantLifecycleEvent event) {
        switch (event.type()) {
            case ACTIVATED -> provisionAdministrator(event);
            case SUSPENDED, TERMINATED -> endSessions(event);
            default -> { }
        }
    }

    private void provisionAdministrator(TenantLifecycleEvent event) {
        Role tenantAdmin = roleRepository.findByNameInTenant(Role.TENANT_ADMIN, event.tenantId()).orElseGet(() -> {
            Role role = Role.builder().roleName(Role.TENANT_ADMIN).type(Role.SYSTEM).status(1).tenantId(event.tenantId())
                    .description("Institution administrator: manages the institution's users, roles and settings").build();
            role.setPermissions(new HashSet<>(permissionRepository.findByScopeOrderByCode(PermissionScope.TENANT)));
            role.setCreatedBy(event.actorId());
            return roleRepository.save(role);
        });
        List<TenantLifecycleEvent.Administrator> admins = event.administrators() == null ? List.of() : event.administrators();
        if (admins.isEmpty()) {
            if (event.contactEmail() == null || event.contactEmail().isBlank()) {
                log.warn("Tenant {} activated without administrators or contact email: no administrator created", event.tenantCode());
                return;
            }
            admins = List.of(new TenantLifecycleEvent.Administrator(event.contactName(), event.contactEmail(), null));
            log.warn("Tenant {} has a single administrator ({}): approvals inside the institution need a second one",
                    event.tenantCode(), event.contactEmail());
        }
        for (TenantLifecycleEvent.Administrator admin : admins) {
            createAdministrator(event, tenantAdmin, admin);
        }
    }

    private void createAdministrator(TenantLifecycleEvent event, Role tenantAdmin, TenantLifecycleEvent.Administrator person) {
        String email = person.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(email)) {
            log.warn("Tenant {}: {} already has an account, no administrator created; create one manually", event.tenantCode(), email);
            return;
        }
        String name = person.name() == null || person.name().isBlank() ? "Administrator" : person.name().trim();
        String[] parts = name.split("\\s+", 2);
        LocalDateTime now = LocalDateTime.now();
        User admin = User.builder()
                .name(name)
                .firstName(parts[0])
                .lastName(parts.length > 1 ? parts[1] : null)
                .email(email)
                .mobileNumber(person.phone())
                .tenantId(event.tenantId())
                .type(UserType.ADMIN)
                // Tenant activation was already approved by a second platform admin
                .approvalStatus(ApprovalStatus.APPROVED)
                .approvedBy(event.actorId())
                .approvedAt(now)
                .status(0)
                .roles(new ArrayList<>(List.of(tenantAdmin)))
                .build();
        admin.setCreatedBy(event.actorId());
        String rawToken = SecureTokens.newToken();
        String code = SecureTokens.newCode();
        UserServiceImpl.prepareActivation(admin, rawToken, code);
        userRepository.save(admin);
        accountNotifier.sendActivation(admin, rawToken, code);
        log.info("Tenant {}: administrator {} created, activation sent", event.tenantCode(), email);
    }

    private void endSessions(TenantLifecycleEvent event) {
        List<User> users = userRepository.findByTenantId(event.tenantId());
        users.forEach(u -> refreshTokenService.revokeAllForUser(u.getId(), "TENANT_SUSPENDED"));
        log.info("Tenant {} suspended: sessions of {} user(s) ended", event.tenantCode(), users.size());
    }
}
