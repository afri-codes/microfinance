package tz.com.microfinace.auth.services;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tz.com.microfinace.auth.entities.*;
import tz.com.microfinace.auth.repositories.AccessChangeRequestRepository;
import tz.com.microfinace.auth.repositories.PermissionRepository;
import tz.com.microfinace.auth.repositories.RoleRepository;
import tz.com.microfinace.auth.repositories.UserRepository;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccessChangeServiceImplTest {
    @Mock AccessChangeRequestRepository requestRepository;
    @Mock RoleRepository roleRepository;
    @Mock PermissionRepository permissionRepository;
    @Mock UserRepository userRepository;
    @InjectMocks AccessChangeServiceImpl service;

    private final UUID tenantId = UUID.randomUUID();
    private final AuthContext maker = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final AuthContext checker = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");

    @Test
    void platformPermissionsCannotBeGrantedInsideAnInstitution() {
        Permission createTenant = Permission.builder().id(UUID.randomUUID()).code("CREATE_TENANT").scope(PermissionScope.PLATFORM).build();
        when(permissionRepository.findAllById(Set.of(createTenant.getId()))).thenReturn(List.of(createTenant));
        assertThatThrownBy(() -> service.open(AccessChangeType.ROLE_PERMISSIONS, UUID.randomUUID(), Set.of(createTenant.getId()), "x", maker))
                .hasMessage("Platform permissions cannot be granted inside an institution");
        verify(requestRepository, never()).save(any());
    }

    @Test
    void rolesOfAnotherInstitutionAreRejected() {
        UUID foreignRole = UUID.randomUUID();
        when(roleRepository.findAllInTenant(Set.of(foreignRole), tenantId)).thenReturn(List.of());
        assertThatThrownBy(() -> service.open(AccessChangeType.USER_ROLES, UUID.randomUUID(), Set.of(foreignRole), "x", maker))
                .hasMessage("One or more roles do not exist in this institution");
    }

    @Test
    void onlyOneOpenRequestPerTarget() {
        UUID roleId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(roleRepository.findAllInTenant(Set.of(roleId), tenantId)).thenReturn(List.of(Role.builder().build()));
        when(requestRepository.findFirstByChangeTypeAndTargetIdAndStatus(AccessChangeType.USER_ROLES, userId, ApprovalStatus.PENDING_APPROVAL))
                .thenReturn(Optional.of(new AccessChangeRequest()));
        assertThatThrownBy(() -> service.open(AccessChangeType.USER_ROLES, userId, Set.of(roleId), "x", maker))
                .hasMessageContaining("already waiting for approval");
    }

    @Test
    void approvalByAnotherAdminAppliesTheNewRolesButNotByTheMaker() {
        Role teller = Role.builder().roleName("TELLER").tenantId(tenantId).build();
        teller.setId(UUID.randomUUID());
        User user = User.builder().email("juma@mwanga.example").tenantId(tenantId).roles(new ArrayList<>()).build();
        user.setId(UUID.randomUUID());
        AccessChangeRequest request = new AccessChangeRequest();
        request.setId(UUID.randomUUID());
        request.setChangeType(AccessChangeType.USER_ROLES);
        request.setTargetId(user.getId());
        request.setTenantId(tenantId);
        request.setRequestedIds(new HashSet<>(Set.of(teller.getId())));
        request.setStatus(ApprovalStatus.PENDING_APPROVAL);
        request.setCreatedBy(maker.userId());
        when(requestRepository.findInTenant(request.getId(), tenantId)).thenReturn(Optional.of(request));

        assertThatThrownBy(() -> service.approve(request.getId(), null, maker)).hasMessage("You cannot approve a change you made");
        assertThat(user.getRoles()).isEmpty();

        when(userRepository.findInTenant(user.getId(), tenantId)).thenReturn(Optional.of(user));
        when(roleRepository.findAllInTenant(Set.of(teller.getId()), tenantId)).thenReturn(List.of(teller));
        service.approve(request.getId(), "fine", checker);

        assertThat(request.getStatus()).isEqualTo(ApprovalStatus.APPROVED);
        assertThat(user.getRoles()).containsExactly(teller);
        assertThat(request.getDecidedBy()).isEqualTo(checker.userId());
    }
}
