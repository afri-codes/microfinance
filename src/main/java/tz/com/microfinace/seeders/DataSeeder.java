package tz.com.microfinace.seeders;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.entities.Role;
import tz.com.microfinace.auth.repositories.PermissionRepository;
import tz.com.microfinace.auth.repositories.RoleRepository;
import tz.com.microfinace.auth.repositories.UserRepository;
import tz.com.microfinace.auth.services.UserService;

/**
 * Start-up seeding: every endpoint permission synced, the super-administrator role (PLATFORM_ADMIN) holding all of
 * them, each institution's TENANT_ADMIN holding every institution permission, and the first super administrators
 * created from BOOTSTRAP_ADMIN_EMAILS (comma-separated, two people so approvals have a maker and a checker) and
 * BOOTSTRAP_ADMIN_PASSWORD (strong; they must change it at first sign-in). Then it says what it found, so a missing
 * super administrator is obvious in the log.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class DataSeeder {
    private final UserService userService;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;

    @Value("${permissions.update:true}")
    private boolean updatePermissions;

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void run() {
        if (updatePermissions) {
            log.info("Application is ready: seeding permissions, built-in roles and super administrators");
            userService.initilizeUserData();
        }
        long permissions = permissionRepository.count();
        int held = roleRepository.findByNameInTenant(Role.PLATFORM_ADMIN, null).map(r -> r.getPermissions().size()).orElse(0);
        long platformStaff = userRepository.countByTenantIdIsNull();
        if (platformStaff == 0) {
            log.warn("No super administrator exists. Set BOOTSTRAP_ADMIN_EMAILS (two emails, comma-separated) and BOOTSTRAP_ADMIN_PASSWORD "
                    + "(" + tz.com.microfinace.auth.services.PasswordPolicy.RULE + ") and restart");
        } else {
            log.info("Super administrators: {} platform user(s); the {} role holds {} of {} permission(s)", platformStaff, Role.PLATFORM_ADMIN, held, permissions);
        }
    }
}
