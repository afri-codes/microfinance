package tz.com.microfinace.auth.services;

import afriUtils.enums.UserType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tz.com.microfinace.auth.entities.*;
import tz.com.microfinace.auth.repositories.MfaChallengeRepository;
import tz.com.microfinace.auth.repositories.UserMfaRepository;
import tz.com.microfinace.auth.repositories.UserRepository;

import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MfaServiceTest {
    private final Map<UUID, UserMfa> mfas = new HashMap<>();
    private final Map<String, MfaChallenge> challenges = new HashMap<>();
    private final UserMfaRepository mfaRepository = mock(UserMfaRepository.class);
    private final MfaChallengeRepository challengeRepository = mock(MfaChallengeRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final AccountNotifier notifier = mock(AccountNotifier.class);
    private final RefreshTokenService refreshTokenService = mock(RefreshTokenService.class);
    private MfaService service;
    private User staff;

    @BeforeEach
    void setUp() {
        service = new MfaService(mfaRepository, challengeRepository, userRepository, notifier, refreshTokenService);
        ReflectionTestUtils.setField(service, "staffRequired", true);
        ReflectionTestUtils.setField(service, "issuer", "Ziwa SACCOS");
        staff = User.builder().name("Daudi Mollel").email("daudi@ziwa.example").type(UserType.ADMIN).build();
        staff.setId(UUID.randomUUID());
        when(userRepository.findById(staff.getId())).thenReturn(Optional.of(staff));
        when(mfaRepository.findByUserId(any())).thenAnswer(inv -> Optional.ofNullable(mfas.get(inv.<UUID>getArgument(0))));
        when(mfaRepository.save(any())).thenAnswer(inv -> {
            UserMfa m = inv.getArgument(0);
            mfas.put(m.getUserId(), m);
            return m;
        });
        doAnswer(inv -> mfas.remove(inv.<UserMfa>getArgument(0).getUserId())).when(mfaRepository).delete(any());
        when(challengeRepository.save(any())).thenAnswer(inv -> {
            MfaChallenge c = inv.getArgument(0);
            challenges.put(c.getTokenHash(), c);
            return c;
        });
        when(challengeRepository.findByTokenHash(any())).thenAnswer(inv -> Optional.ofNullable(challenges.get(inv.<String>getArgument(0))));
        doAnswer(inv -> challenges.values().removeIf(c -> c.getUserId().equals(inv.getArgument(0)) && c.getUsedAt() == null))
                .when(challengeRepository).deleteOpenFor(any());
    }

    @Test
    void totpMatchesTheRfc6238TestVectors() {
        String secret = Totp.base32("12345678901234567890".getBytes());
        assertThat(secret).isEqualTo("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
        assertThat(Totp.code(secret, Totp.step(Instant.ofEpochSecond(59)))).isEqualTo("287082");
        assertThat(Totp.code(secret, Totp.step(Instant.ofEpochSecond(1111111109)))).isEqualTo("081804");
        assertThat(Totp.code(secret, Totp.step(Instant.ofEpochSecond(1234567890)))).isEqualTo("005924");
        assertThat(Totp.uri("Ziwa SACCOS", "daudi@ziwa.example", secret))
                .startsWith("otpauth://totp/Ziwa%20SACCOS:daudi%40ziwa.example?secret=" + secret + "&issuer=Ziwa%20SACCOS");
    }

    @Test
    void firstSignInEnrolsTheAppThenItsCodesWorkOnceEach() {
        MfaService.Challenge enrol = service.start(staff, "10.0.0.1");
        assertThat(enrol.method()).isEqualTo(MfaMethod.ENROLL);
        assertThat(enrol.setupUri()).contains("secret=" + enrol.setupSecret());

        assertThat(service.verify(enrol.token(), "000000").ok()).isFalse();
        String code = now(enrol.setupSecret());
        MfaService.Verification enrolled = service.verify(enrol.token(), code);
        assertThat(enrolled.ok()).isTrue();
        assertThat(enrolled.recoveryCodes()).hasSize(10).allMatch(c -> c.matches("[a-z2-9]{5}-[a-z2-9]{5}"));
        assertThat(service.verify(enrol.token(), code).error()).contains("expired"); // a challenge is used once

        MfaService.Challenge next = service.start(staff, "10.0.0.1");
        assertThat(next.method()).isEqualTo(MfaMethod.TOTP);
        assertThat(service.verify(next.token(), code).ok()).as("the same code cannot be replayed").isFalse();

        // A recovery code works once
        String recovery = enrolled.recoveryCodes().get(3);
        assertThat(service.verify(next.token(), recovery).method()).isEqualTo(MfaMethod.RECOVERY_CODE);
        MfaService.Challenge again = service.start(staff, "10.0.0.1");
        assertThat(service.verify(again.token(), recovery).ok()).isFalse();
        assertThat(service.status(staff.getId()).recoveryCodesLeft()).isEqualTo(9);
    }

    @Test
    void fiveWrongCodesEndTheChallenge() {
        MfaService.Challenge c = service.start(staff, null);
        for (int i = 1; i <= 4; i++) assertThat(service.verify(c.token(), "123456").error()).contains((5 - i) + " attempt(s) left");
        assertThat(service.verify(c.token(), "123456").error()).contains("sign in again");
        assertThat(service.verify(c.token(), now(c.setupSecret())).ok()).isFalse();
    }

    @Test
    void withoutAnAppTheCodeGoesBySmsAndResendsAreLimited() {
        staff.setMobileNumber("+255 754 111 222");
        when(notifier.smsConfigured()).thenReturn(true);
        String[] sent = new String[1];
        when(notifier.sendMfaCode(eq(staff), any())).thenAnswer(inv -> {
            sent[0] = inv.getArgument(1);
            return true;
        });

        MfaService.Challenge c = service.start(staff, null);
        assertThat(c.method()).isEqualTo(MfaMethod.SMS);
        assertThat(c.smsTo()).isEqualTo("*********222");
        assertThatThrownBy(() -> service.sms(c.token())).hasMessageContaining("Wait a minute");
        assertThat(service.verify(c.token(), sent[0]).ok()).isTrue();
    }

    @Test
    void anAdministratorResetRemovesTheAppAndSignsTheUserOut() {
        MfaService.Challenge enrol = service.start(staff, null);
        service.verify(enrol.token(), now(enrol.setupSecret()));

        service.reset(staff.getId());

        assertThat(service.status(staff.getId()).authenticatorApp()).isFalse();
        verify(refreshTokenService).revokeAllForUser(staff.getId(), "MFA reset by an administrator");
        assertThat(service.start(staff, null).method()).isEqualTo(MfaMethod.ENROLL);
        User customer = User.builder().type(UserType.CUSTOMER).build();
        assertThat(service.required(customer)).isFalse();
    }

    private static String now(String secret) {
        return Totp.code(secret, Totp.step(Instant.now()));
    }
}
