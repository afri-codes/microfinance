package tz.com.microfinace.auth.services;

import afriSecurity.security.JwtIssuer;
import afriSecurity.security.dto.UserInfo;
import afriUtils.enums.UserType;
import afriUtils.responses.AfriException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import tz.com.microfinace.auth.AuthTokenProperties;
import tz.com.microfinace.auth.dto.ForgotPasswordDto;
import tz.com.microfinace.auth.dto.LoginRequest;
import tz.com.microfinace.auth.dto.LoginResponse;
import tz.com.microfinace.auth.dto.UserCodeActivation;
import tz.com.microfinace.auth.entities.*;
import tz.com.microfinace.auth.repositories.LoginAttemptRepository;
import tz.com.microfinace.auth.repositories.PasswordResetTokenRepository;
import tz.com.microfinace.auth.repositories.UserRepository;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.entities.TenantStatus;
import tz.com.microfinace.tenant.services.TenantService;

import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthenticationServiceImplTest {
    @Mock UserRepository userRepository;
    @Mock PasswordResetTokenRepository passwordResetTokenRepository;
    @Mock LoginAttemptRepository loginAttemptRepository;
    @Mock PasswordEncoder passwordEncoder;
    @Mock AccessTokenIssuer jwtIssuer;
    @Mock tz.com.microfinace.auth.repositories.PasswordHistoryRepository passwordHistoryRepository;
    @Mock org.springframework.context.ApplicationEventPublisher events;
    @Mock tz.com.microfinace.fieldOps.services.OrgUnitDirectory orgUnits;
    @Mock RefreshTokenService refreshTokenService;
    @Mock AccountNotifier accountNotifier;
    @Mock TenantService tenantService;
    @Mock MfaService mfaService;
    AuthTokenProperties tokenProperties = new AuthTokenProperties();
    AuthenticationServiceImpl service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID branchId = UUID.randomUUID();
    private User user;

    @BeforeEach
    void setUp() {
        service = new AuthenticationServiceImpl(userRepository, passwordResetTokenRepository, loginAttemptRepository, passwordEncoder,
                refreshTokenService, tokenProperties, accountNotifier, tenantService, mock(tz.com.microfinace.audit.services.AuditService.class), mfaService,
                passwordHistoryRepository, jwtIssuer, events, orgUnits);
        ReflectionTestUtils.setField(service, "maxAttempts", 5);
        ReflectionTestUtils.setField(service, "passwordExpiryDays", 90L);
        Permission createCustomer = Permission.builder().code("CREATE_CUSTOMER").scope(PermissionScope.TENANT).build();
        Permission viewLoans = Permission.builder().code("VIEW_LOANS").scope(PermissionScope.TENANT).build();
        Role officer = Role.builder().roleName("LOAN_OFFICER").permissions(new HashSet<>(Set.of(createCustomer, viewLoans))).build();
        user = User.builder().name("Asha Juma").email("asha@mwanga.example").password("HASH").tenantId(tenantId).branchId(branchId)
                .type(UserType.ADMIN).status(1).approvalStatus(ApprovalStatus.APPROVED).lastPassChangeAt(LocalDateTime.now())
                .roles(new ArrayList<>(List.of(officer))).build();
        user.setId(UUID.randomUUID());
    }

    @Test
    void wrongPasswordAndUnknownUserGetTheSameAnswerAndCountAsFailures() {
        when(userRepository.findByEmailIgnoreCase("asha@mwanga.example")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong", "HASH")).thenReturn(false);
        when(userRepository.findByEmailIgnoreCase("ghost@mwanga.example")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.authenticate(login("asha@mwanga.example", "wrong")))
                .hasMessage("Invalid username or password provided");
        assertThatThrownBy(() -> service.authenticate(login("ghost@mwanga.example", "anything")))
                .hasMessage("Invalid username or password provided");
        verify(loginAttemptRepository, times(2)).save(any(LoginAttempt.class));
        verifyNoInteractions(refreshTokenService);
    }

    @Test
    void fifthFailureLocksSignInForFiveMinutes() {
        LoginAttempt fourFailures = LoginAttempt.builder().userName("asha@mwanga.example").attempts(4).round(0).build();
        when(loginAttemptRepository.findFirstByUserNameOrderByCreatedAtDesc("asha@mwanga.example")).thenReturn(Optional.of(fourFailures));

        service.recordFailedAttempt("asha@mwanga.example", "10.0.0.1");

        assertThat(fourFailures.getAttempts()).isEqualTo(5);
        assertThat(fourFailures.getLockoutUntil()).isBetween(LocalDateTime.now().plusMinutes(4), LocalDateTime.now().plusMinutes(6));
        assertThatThrownBy(() -> service.preLoginChecks("asha@mwanga.example")).hasMessageContaining("temporarily locked until");
    }

    @Test
    void correctPasswordStillRefusedWhileWaitingForApprovalOrWhenInstitutionIsSuspended() {
        when(userRepository.findByEmailIgnoreCase("asha@mwanga.example")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("right", "HASH")).thenReturn(true);

        user.setApprovalStatus(ApprovalStatus.PENDING_APPROVAL);
        assertThatThrownBy(() -> service.authenticate(login("asha@mwanga.example", "right"))).hasMessage("User account is waiting for approval");

        user.setApprovalStatus(ApprovalStatus.APPROVED);
        when(tenantService.getTenant(tenantId)).thenReturn(tenant(TenantStatus.SUSPENDED));
        assertThatThrownBy(() -> service.authenticate(login("asha@mwanga.example", "right")))
                .hasMessage("Your institution's account is suspended");
        verifyNoInteractions(refreshTokenService);
    }

    @Test
    void successfulSignInPutsTenantBranchAndRolePermissionsInTheToken() {
        when(userRepository.findByEmailIgnoreCase("asha@mwanga.example")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("right", "HASH")).thenReturn(true);
        when(tenantService.getTenant(tenantId)).thenReturn(tenant(TenantStatus.ACTIVE));
        when(refreshTokenService.issueForLogin(user.getId()))
                .thenReturn(new RefreshTokenService.Issued("raw-refresh", LocalDateTime.now().plusDays(7), user.getId()));
        when(jwtIssuer.issue(any(), any())).thenReturn("jwt");

        LoginResponse response = service.authenticate(login("asha@mwanga.example", "right"));

        ArgumentCaptor<AccessTokenIssuer.Claims> claims = ArgumentCaptor.forClass(AccessTokenIssuer.Claims.class);
        verify(jwtIssuer).issue(claims.capture(), any());
        assertThat(claims.getValue().tenantId()).isEqualTo(tenantId.toString());
        assertThat(claims.getValue().branchId()).isEqualTo(branchId.toString());
        assertThat(claims.getValue().permissions()).containsExactly("CREATE_CUSTOMER", "VIEW_LOANS");
        assertThat(claims.getValue().roles()).containsExactly("LOAN_OFFICER");
        assertThat(claims.getValue().locale()).as("tenant without settings: English").isEqualTo("en");
        verify(events).publishEvent(any(UserAccessEvent.class));
        assertThat(response.getTenantId()).isEqualTo(tenantId.toString());
        assertThat(response.getRefreshToken()).isEqualTo("raw-refresh");
        verify(loginAttemptRepository).deleteByUserName("asha@mwanga.example");
        assertThat(user.getLastLogin()).isNotNull();
    }

    @Test
    void signInFromOutsideTheAllowedNetworkIsRefused() {
        user.setAllowedIps("10.20.0.0/16, 196.41.32.7");
        when(userRepository.findByEmailIgnoreCase("asha@mwanga.example")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("right", "HASH")).thenReturn(true);
        when(tenantService.getTenant(tenantId)).thenReturn(tenant(TenantStatus.ACTIVE));
        LoginRequest outside = login("asha@mwanga.example", "right");
        outside.setIp("41.59.1.1");
        assertThatThrownBy(() -> service.authenticate(outside)).hasMessageContaining("not allowed from this network");
        verifyNoInteractions(refreshTokenService);
    }

    @Test
    void aRecentPasswordCannotBeReused() {
        when(passwordEncoder.matches("Old-Passw0rd!x", "HASH")).thenReturn(false);
        when(passwordEncoder.matches("Old-Passw0rd!x", "OLD-HASH")).thenReturn(true);
        tz.com.microfinace.auth.entities.PasswordHistory old = new tz.com.microfinace.auth.entities.PasswordHistory();
        old.setPasswordHash("OLD-HASH");
        when(passwordHistoryRepository.findByUserIdOrderByCreatedAtDesc(eq(user.getId()), any())).thenReturn(List.of(old));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("current", "HASH")).thenReturn(true);
        tz.com.microfinace.auth.dto.PasswordChangeDto change = new tz.com.microfinace.auth.dto.PasswordChangeDto();
        change.setOldPassword("current");
        change.setNewPassword("Old-Passw0rd!x");
        assertThatThrownBy(() -> service.doChangePassword(change, user.getId())).hasMessageContaining("not used for your last 5");
    }

    @Test
    void forgotPasswordForUnknownEmailRevealsNothing() {
        when(userRepository.findByEmailIgnoreCase("ghost@mwanga.example")).thenReturn(Optional.empty());
        service.doForgetPassword(new ForgotPasswordDto("ghost@mwanga.example"));
        verifyNoInteractions(passwordResetTokenRepository, accountNotifier);
    }

    @Test
    void activationCodeLocksAfterThreeWrongTriesAndTheRightCodeSetsTheChosenPassword() {
        User pending = User.builder().email("baraka@mwanga.example").approvalStatus(ApprovalStatus.APPROVED).status(0)
                .activationAttempts(0).activationLocked(false).build();
        UserServiceImpl.prepareActivation(pending, "raw-token", "123456");
        when(userRepository.findByEmailIgnoreCase("baraka@mwanga.example")).thenReturn(Optional.of(pending));

        for (int i = 1; i <= 2; i++) {
            assertThatThrownBy(() -> service.activateDeactivateUserAccount(activation("000000"))).hasMessageContaining("Invalid code");
        }
        assertThat(pending.getActivationLocked()).isFalse();
        when(passwordEncoder.encode("Strong-Pass-2026")).thenReturn("BCRYPT");
        service.activateDeactivateUserAccount(activation("123456"));
        assertThat(pending.getStatus()).isEqualTo(1);
        assertThat(pending.getPassword()).isEqualTo("BCRYPT");
        assertThat(pending.getActivationCode()).isNull();

        User other = User.builder().email("baraka@mwanga.example").approvalStatus(ApprovalStatus.APPROVED).status(0)
                .activationAttempts(0).activationLocked(false).build();
        UserServiceImpl.prepareActivation(other, "raw-token", "123456");
        when(userRepository.findByEmailIgnoreCase("baraka@mwanga.example")).thenReturn(Optional.of(other));
        for (int i = 1; i <= 3; i++) {
            assertThatThrownBy(() -> service.activateDeactivateUserAccount(activation("000000"))).isInstanceOf(AfriException.class);
        }
        assertThat(other.getActivationLocked()).isTrue();
        assertThatThrownBy(() -> service.activateDeactivateUserAccount(activation("123456"))).hasMessageContaining("Too many failed attempts");
    }

    @Test
    void weakPasswordIsRefusedAtActivation() {
        User pending = User.builder().email("baraka@mwanga.example").approvalStatus(ApprovalStatus.APPROVED).status(0)
                .activationAttempts(0).activationLocked(false).build();
        UserServiceImpl.prepareActivation(pending, "raw-token", "123456");
        when(userRepository.findByEmailIgnoreCase("baraka@mwanga.example")).thenReturn(Optional.of(pending));
        assertThatThrownBy(() -> service.activateDeactivateUserAccount(new UserCodeActivation("baraka@mwanga.example", "123456", "password1")))
                .hasMessageContaining("strength requirements");
        assertThat(pending.getStatus()).isZero();
    }

    private static LoginRequest login(String email, String password) {
        return new LoginRequest(email, password, "10.0.0.1");
    }

    private static UserCodeActivation activation(String code) {
        return new UserCodeActivation("baraka@mwanga.example", code, "Strong-Pass-2026");
    }

    private TenantResponse tenant(TenantStatus status) {
        TenantResponse t = new TenantResponse();
        t.setId(tenantId);
        t.setStatus(status);
        return t;
    }
}
