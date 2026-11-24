package tz.com.microfinace.auth.services;

import afriUtils.enums.UserType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tz.com.microfinace.auth.entities.*;
import tz.com.microfinace.auth.repositories.PermissionRepository;
import tz.com.microfinace.auth.repositories.RoleRepository;
import tz.com.microfinace.auth.repositories.UserRepository;
import tz.com.microfinace.tenant.entities.TenantStatus;
import tz.com.microfinace.tenant.services.TenantLifecycleEvent;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TenantAccessListenerTest {
    @Mock RoleRepository roleRepository;
    @Mock PermissionRepository permissionRepository;
    @Mock UserRepository userRepository;
    @Mock RefreshTokenService refreshTokenService;
    @Mock AccountNotifier accountNotifier;
    @InjectMocks TenantAccessListener listener;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID platformChecker = UUID.randomUUID();

    @Test
    void activationCreatesTheTenantAdminRoleAndTheContactAsFirstAdministrator() {
        Permission createCustomer = Permission.builder().code("CREATE_CUSTOMER").scope(PermissionScope.TENANT).build();
        when(roleRepository.findByNameInTenant(Role.TENANT_ADMIN, tenantId)).thenReturn(Optional.empty());
        when(permissionRepository.findByScopeOrderByCode(PermissionScope.TENANT)).thenReturn(List.of(createCustomer));
        when(roleRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.existsByEmailIgnoreCase("asha@mwanga.example")).thenReturn(false);

        listener.onTenantEvent(event(TenantLifecycleEvent.Type.ACTIVATED, "Asha@Mwanga.example"));

        ArgumentCaptor<Role> role = ArgumentCaptor.forClass(Role.class);
        verify(roleRepository).save(role.capture());
        assertThat(role.getValue().getTenantId()).isEqualTo(tenantId);
        assertThat(role.getValue().isSystem()).isTrue();
        assertThat(role.getValue().getPermissions()).containsExactly(createCustomer);

        ArgumentCaptor<User> admin = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(admin.capture());
        assertThat(admin.getValue().getEmail()).isEqualTo("asha@mwanga.example");
        assertThat(admin.getValue().getTenantId()).isEqualTo(tenantId);
        assertThat(admin.getValue().getType()).isEqualTo(UserType.ADMIN);
        assertThat(admin.getValue().getApprovalStatus()).isEqualTo(ApprovalStatus.APPROVED);
        assertThat(admin.getValue().getApprovedBy()).isEqualTo(platformChecker);
        assertThat(admin.getValue().getStatus()).isZero();
        assertThat(admin.getValue().getFirstName()).isEqualTo("Asha");
        verify(accountNotifier).sendActivation(eq(admin.getValue()), anyString(), anyString());
    }

    @Test
    void everyListedAdministratorGetsAnAccount() {
        when(roleRepository.findByNameInTenant(Role.TENANT_ADMIN, tenantId)).thenReturn(Optional.of(Role.builder().roleName(Role.TENANT_ADMIN).build()));
        when(userRepository.existsByEmailIgnoreCase(anyString())).thenReturn(false);
        listener.onTenantEvent(new TenantLifecycleEvent(TenantLifecycleEvent.Type.ACTIVATED, tenantId, "mwanga", TenantStatus.ACTIVE,
                "Asha Juma", "asha@mwanga.example", List.of(new TenantLifecycleEvent.Administrator("Asha Juma", "asha@mwanga.example", null),
                new TenantLifecycleEvent.Administrator("Baraka Mushi", "baraka@mwanga.example", "+255713000002")), platformChecker));
        ArgumentCaptor<User> admins = ArgumentCaptor.forClass(User.class);
        verify(userRepository, times(2)).save(admins.capture());
        assertThat(admins.getAllValues()).extracting(User::getEmail).containsExactly("asha@mwanga.example", "baraka@mwanga.example");
        verify(accountNotifier, times(2)).sendActivation(any(), anyString(), anyString());
    }

    @Test
    void contactWithAnExistingAccountIsNotDuplicated() {
        when(roleRepository.findByNameInTenant(Role.TENANT_ADMIN, tenantId)).thenReturn(Optional.of(Role.builder().build()));
        when(userRepository.existsByEmailIgnoreCase("asha@mwanga.example")).thenReturn(true);
        listener.onTenantEvent(event(TenantLifecycleEvent.Type.ACTIVATED, "asha@mwanga.example"));
        verify(userRepository, never()).save(any());
        verifyNoInteractions(accountNotifier);
    }

    @Test
    void suspensionEndsEverySessionInTheInstitution() {
        User a = User.builder().build();
        a.setId(UUID.randomUUID());
        User b = User.builder().build();
        b.setId(UUID.randomUUID());
        when(userRepository.findByTenantId(tenantId)).thenReturn(List.of(a, b));
        listener.onTenantEvent(event(TenantLifecycleEvent.Type.SUSPENDED, "asha@mwanga.example"));
        verify(refreshTokenService).revokeAllForUser(a.getId(), "TENANT_SUSPENDED");
        verify(refreshTokenService).revokeAllForUser(b.getId(), "TENANT_SUSPENDED");
    }

    private TenantLifecycleEvent event(TenantLifecycleEvent.Type type, String email) {
        return new TenantLifecycleEvent(type, tenantId, "mwanga", TenantStatus.ACTIVE, "Asha Juma", email, List.of(), platformChecker);
    }
}
