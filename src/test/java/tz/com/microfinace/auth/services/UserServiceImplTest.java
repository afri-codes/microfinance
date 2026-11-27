package tz.com.microfinace.auth.services;

import afriUtils.enums.UserType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tz.com.microfinace.auth.dto.UserDto;
import tz.com.microfinace.auth.dto.UserResponse;
import tz.com.microfinace.auth.entities.*;
import tz.com.microfinace.auth.repositories.AccessChangeRequestRepository;
import tz.com.microfinace.auth.repositories.UserRepository;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.services.TenantService;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {
    @Mock UserRepository userRepository;
    @Mock org.springframework.context.ApplicationEventPublisher events;
    @Mock AccessChangeRequestRepository accessChangeRequestRepository;
    @Mock AccessChangeService accessChangeService;
    @Mock RefreshTokenService refreshTokenService;
    @Mock AccountNotifier accountNotifier;
    @Mock tz.com.microfinace.fieldOps.services.OrgUnitDirectory orgUnitDirectory;
    @Mock TenantService tenantService;
    @InjectMocks UserServiceImpl service;

    private final UUID tenantId = UUID.randomUUID();
    private final AuthContext maker = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final AuthContext checker = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");

    @Test
    void newUserWaitsForApprovalInTheMakersInstitutionWithItsRolesRequested() {
        UUID roleId = UUID.randomUUID();
        country("TZ");
        when(userRepository.save(any())).thenAnswer(inv -> { User u = inv.getArgument(0); u.setId(UUID.randomUUID()); return u; });

        UserResponse created = service.createUser(dto(Set.of(roleId)), maker);

        assertThat(created.getApprovalStatus()).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
        assertThat(created.getTenantId()).isEqualTo(tenantId);
        assertThat(created.getUserType()).isEqualTo(UserType.ADMIN.name());
        assertThat(created.getCreatedBy()).isEqualTo(maker.userId());
        assertThat(created.getEmail()).isEqualTo("juma@mwanga.example");
        verify(accessChangeService).open(eq(AccessChangeType.USER_ROLES), eq(created.getId()), eq(Set.of(roleId)), any(), eq(maker));
        verifyNoInteractions(accountNotifier);
    }

    @Test
    void makerCannotApproveTheirOwnUserButAnotherAdminCanAndActivationIsSent() {
        User pending = pendingUser();
        when(userRepository.findInTenant(pending.getId(), tenantId)).thenReturn(Optional.of(pending));

        assertThatThrownBy(() -> service.approveUser(pending.getId(), null, maker)).hasMessage("You cannot approve a change you made");
        assertThat(pending.getApprovalStatus()).isEqualTo(ApprovalStatus.PENDING_APPROVAL);

        AccessChangeRequest initialRoles = new AccessChangeRequest();
        when(accessChangeRequestRepository.findFirstByChangeTypeAndTargetIdAndStatus(AccessChangeType.USER_ROLES, pending.getId(),
                ApprovalStatus.PENDING_APPROVAL)).thenReturn(Optional.of(initialRoles));
        service.approveUser(pending.getId(), "ok", checker);

        assertThat(pending.getApprovalStatus()).isEqualTo(ApprovalStatus.APPROVED);
        assertThat(pending.getApprovedBy()).isEqualTo(checker.userId());
        verify(accessChangeService).decide(initialRoles, true, "ok", checker);
        ArgumentCaptor<String> rawToken = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(accountNotifier).sendActivation(eq(pending), rawToken.capture(), code.capture());
        // Only hashes are stored; the raw values go to the user
        assertThat(pending.getActivationToken()).isEqualTo(SecureTokens.hash(rawToken.getValue())).isNotEqualTo(rawToken.getValue());
        assertThat(pending.getActivationCode()).isEqualTo(SecureTokens.hash(code.getValue()));
    }

    @Test
    void anotherInstitutionsUserIsNotFound() {
        UUID foreignUser = UUID.randomUUID();
        when(userRepository.findInTenant(foreignUser, tenantId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getUser(foreignUser, maker)).hasMessage("User not found");
    }

    @Test
    void lockingEndsSessionsAndYouCannotLockYourself() {
        assertThatThrownBy(() -> service.lockUser(maker.userId(), maker)).hasMessage("You cannot lock your own account");
        User target = pendingUser();
        when(userRepository.findInTenant(target.getId(), tenantId)).thenReturn(Optional.of(target));
        when(userRepository.save(target)).thenReturn(target);
        service.lockUser(target.getId(), maker);
        assertThat(target.getIsLocked()).isTrue();
        verify(refreshTokenService).revokeAllForUser(target.getId(), "ACCOUNT_LOCKED");
    }

    private User pendingUser() {
        User u = User.builder().email("juma@mwanga.example").name("Juma Hassan").tenantId(tenantId).type(UserType.ADMIN)
                .approvalStatus(ApprovalStatus.PENDING_APPROVAL).status(0).build();
        u.setId(UUID.randomUUID());
        u.setCreatedBy(maker.userId());
        return u;
    }

    @Test
    void aKenyanInstitutionsStaffNumberGetsKenyasCallingCode() {
        country("KE");
        when(userRepository.save(any())).thenAnswer(inv -> { User u = inv.getArgument(0); u.setId(UUID.randomUUID()); return u; });

        service.createUser(new UserDto("Kipchoge", null, "Rotich", "kipchoge@jamii.example", "0722 123 777", null, Set.of(UUID.randomUUID())), maker);

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(saved.capture());
        assertThat(saved.getValue().getMobileNumber()).isEqualTo("+254722123777");
    }

    private void country(String code) {
        TenantResponse t = new TenantResponse();
        t.setCountryCode(code);
        when(tenantService.getTenant(tenantId)).thenReturn(t);
    }

    private static UserDto dto(Set<UUID> roles) {
        return new UserDto("Juma", null, "Hassan", "Juma@Mwanga.example", "+255713000123", null, roles);
    }
}
