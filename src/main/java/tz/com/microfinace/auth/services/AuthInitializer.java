package tz.com.microfinace.auth.services;

import afriSecurity.permissions.entities.PermissionEndpoint;
import afriSecurity.permissions.services.PermissionService;
import afriUtils.enums.UserType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.entities.*;
import tz.com.microfinace.auth.repositories.PermissionRepository;
import tz.com.microfinace.auth.repositories.RoleRepository;
import tz.com.microfinace.auth.repositories.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Start-up set-up for authorization (run by seeders.DataSeeder once the application is ready):
 * <ol>
 *   <li>copies every @Permission code that afriSecurity registered into the permissions table, marking endpoints under
 *       /api/platform/ as PLATFORM scope;</li>
 *   <li>keeps the built-in roles complete: PLATFORM_ADMIN has every permission, each tenant's TENANT_ADMIN every
 *       tenant permission, so new endpoints need no manual grants;</li>
 *   <li>creates the first platform administrators from auth.bootstrap.* when the platform has no staff yet.</li>
 * </ol>
 * No account or password is ever built into the code: without BOOTSTRAP_ADMIN_PASSWORD nothing is created.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class AuthInitializer {
    static final String PLATFORM_URL_PREFIX = "/api/platform/";

    private final PermissionService endpointPermissions;
    private final PermissionRepository permissionRepository;
    private final RoleRepository roleRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${auth.bootstrap.admin-emails:${BOOTSTRAP_ADMIN_EMAILS:}}")
    private String bootstrapEmails;
    @Value("${auth.bootstrap.admin-password:${BOOTSTRAP_ADMIN_PASSWORD:}}")
    private String bootstrapPassword;

    @Transactional
    public void initialize() {
        syncPermissions();
        refreshSystemRoles();
        bootstrapPlatformAdmins();
    }

    @Transactional
    public void syncPermissions() {
        Map<String, Permission> existing = permissionRepository.findAll().stream()
                .collect(Collectors.toMap(Permission::getCode, Function.identity(), (a, b) -> a));
        int added = 0;
        int updated = 0;
        for (PermissionEndpoint endpoint : endpointPermissions.getAllPermissions()) {
            if (endpoint.getCode() == null || endpoint.getCode().isBlank()) {
                continue;
            }
            PermissionScope scope = endpoint.getUrl() != null && endpoint.getUrl().startsWith(PLATFORM_URL_PREFIX)
                    ? PermissionScope.PLATFORM : PermissionScope.TENANT;
            Permission permission = existing.get(endpoint.getCode());
            if (permission == null) {
                permission = Permission.builder().code(endpoint.getCode()).build();
                existing.put(permission.getCode(), permission);
                added++;
            } else if (Objects.equals(permission.getName(), endpoint.getName()) && Objects.equals(permission.getUrl(), endpoint.getUrl())
                    && Objects.equals(permission.getHttpMethod(), endpoint.getMethod()) && permission.getScope() == scope
                    && Objects.equals(permission.getDescription(), endpoint.getDescription())) {
                continue;
            } else {
                updated++;
            }
            permission.setName(endpoint.getName());
            permission.setDescription(endpoint.getDescription());
            permission.setServiceName(endpoint.getServiceName());
            permission.setUrl(endpoint.getUrl());
            permission.setHttpMethod(endpoint.getMethod());
            permission.setScope(scope);
            permissionRepository.save(permission);
        }
        log.info("Permissions synced: {} added, {} updated, {} total", added, updated, existing.size());
    }

    @Transactional
    public void refreshSystemRoles() {
        List<Permission> all = permissionRepository.findAll();
        Set<Permission> tenantPermissions = all.stream().filter(p -> p.getScope() == PermissionScope.TENANT).collect(Collectors.toSet());

        Role platformAdmin = roleRepository.findByNameInTenant(Role.PLATFORM_ADMIN, null).orElseGet(() ->
                Role.builder().roleName(Role.PLATFORM_ADMIN).type(Role.SYSTEM).status(1)
                        .description("Platform operator administrator: onboards institutions and manages platform staff").build());
        platformAdmin.setPermissions(new HashSet<>(all));
        roleRepository.save(platformAdmin);

        for (Role role : roleRepository.findAll()) {
            if (role.isSystem() && Role.TENANT_ADMIN.equals(role.getRoleName()) && role.getTenantId() != null
                    && !role.getPermissions().containsAll(tenantPermissions)) {
                role.setPermissions(new HashSet<>(tenantPermissions));
                roleRepository.save(role);
            }
        }
    }

    /** Two accounts, because every platform action needs a maker and a different checker. */
    @Transactional
    public void bootstrapPlatformAdmins() {
        if (userRepository.countByTenantIdIsNull() > 0) {
            return;
        }
        List<String> emails = Arrays.stream(bootstrapEmails.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .map(s -> s.toLowerCase(Locale.ROOT)).distinct().toList();
        if (emails.isEmpty() || bootstrapPassword == null || bootstrapPassword.isBlank()) {
            log.warn("No platform administrators exist and BOOTSTRAP_ADMIN_EMAILS / BOOTSTRAP_ADMIN_PASSWORD are not set: none created");
            return;
        }
        if (!PasswordPolicy.isStrong(bootstrapPassword)) {
            log.error("BOOTSTRAP_ADMIN_PASSWORD is too weak ({}): no platform administrator created", PasswordPolicy.RULE);
            return;
        }
        if (emails.size() < 2) {
            log.warn("Only one bootstrap administrator configured: approvals need a second person, add another email");
        }
        Role platformAdmin = roleRepository.findByNameInTenant(Role.PLATFORM_ADMIN, null).orElseThrow();
        LocalDateTime now = LocalDateTime.now();
        for (String email : emails) {
            if (userRepository.existsByEmailIgnoreCase(email)) {
                log.warn("Bootstrap administrator {} skipped: the email is already used", email);
                continue;
            }
            User admin = User.builder()
                    .name("Platform Administrator")
                    .firstName("Platform")
                    .lastName("Administrator")
                    .email(email)
                    .type(UserType.SUPER_ADMIN)
                    .password(passwordEncoder.encode(bootstrapPassword))
                    .lastPassChangeAt(now)
                    .passChange(0) // 0 tells the client to make the user choose a new password
                    .status(1)
                    .active(true)
                    .approvalStatus(ApprovalStatus.APPROVED)
                    .approvedAt(now)
                    .roles(new ArrayList<>(List.of(platformAdmin)))
                    .build();
            userRepository.save(admin);
            log.info("Created bootstrap platform administrator {}", email);
        }
    }
}
