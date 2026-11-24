package tz.com.microfinace.auth.services;

import afriSecurity.permissions.entities.PermissionEndpoint;
import afriSecurity.permissions.services.PermissionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import tz.com.microfinace.auth.entities.Permission;
import tz.com.microfinace.auth.entities.PermissionScope;
import tz.com.microfinace.auth.entities.Role;
import tz.com.microfinace.auth.entities.User;
import tz.com.microfinace.auth.repositories.PermissionRepository;
import tz.com.microfinace.auth.repositories.RoleRepository;
import tz.com.microfinace.auth.repositories.UserRepository;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthInitializerTest {
    @Mock PermissionService endpointPermissions;
    @Mock PermissionRepository permissionRepository;
    @Mock RoleRepository roleRepository;
    @Mock UserRepository userRepository;
    @Mock PasswordEncoder passwordEncoder;
    @InjectMocks AuthInitializer initializer;

    @Test
    void endpointsUnderApiPlatformBecomePlatformPermissions() {
        when(permissionRepository.findAll()).thenReturn(List.of());
        when(endpointPermissions.getAllPermissions()).thenReturn(List.of(
                endpoint("CREATE_TENANT", "/api/platform/tenants"), endpoint("REGISTER_USER", "/api/users")));

        initializer.syncPermissions();

        ArgumentCaptor<Permission> saved = ArgumentCaptor.forClass(Permission.class);
        verify(permissionRepository, times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(Permission::getCode, Permission::getScope).containsExactly(
                org.assertj.core.groups.Tuple.tuple("CREATE_TENANT", PermissionScope.PLATFORM),
                org.assertj.core.groups.Tuple.tuple("REGISTER_USER", PermissionScope.TENANT));
    }

    @Test
    void noBootstrapAdministratorWithoutAConfiguredPassword() {
        when(userRepository.countByTenantIdIsNull()).thenReturn(0L);
        ReflectionTestUtils.setField(initializer, "bootstrapEmails", "ops@platform.example,approver@platform.example");
        ReflectionTestUtils.setField(initializer, "bootstrapPassword", "");
        initializer.bootstrapPlatformAdmins();
        verify(userRepository, never()).save(any());

        ReflectionTestUtils.setField(initializer, "bootstrapPassword", "weak");
        initializer.bootstrapPlatformAdmins();
        verify(userRepository, never()).save(any());
    }

    @Test
    void createsTheConfiguredPlatformAdministratorsOnce() {
        when(userRepository.countByTenantIdIsNull()).thenReturn(0L);
        when(roleRepository.findByNameInTenant(Role.PLATFORM_ADMIN, null)).thenReturn(Optional.of(Role.builder().roleName(Role.PLATFORM_ADMIN).build()));
        when(passwordEncoder.encode("Bootstrap-Pass-2026")).thenReturn("BCRYPT");
        ReflectionTestUtils.setField(initializer, "bootstrapEmails", "Ops@Platform.example, approver@platform.example");
        ReflectionTestUtils.setField(initializer, "bootstrapPassword", "Bootstrap-Pass-2026");

        initializer.bootstrapPlatformAdmins();

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository, times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(User::getEmail).containsExactly("ops@platform.example", "approver@platform.example");
        assertThat(saved.getAllValues()).allSatisfy(u -> {
            assertThat(u.getTenantId()).isNull();
            assertThat(u.getPassword()).isEqualTo("BCRYPT");
            assertThat(u.getPassChange()).isZero();
        });
    }

    private static PermissionEndpoint endpoint(String code, String url) {
        PermissionEndpoint e = new PermissionEndpoint("microfinance");
        e.setCode(code);
        e.setName(code);
        e.setUrl(url);
        e.setMethod("POST");
        return e;
    }
}
