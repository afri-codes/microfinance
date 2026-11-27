package tz.com.microfinace.auth.services;

import com.webauthn4j.data.*;
import com.webauthn4j.data.attestation.statement.COSEAlgorithmIdentifier;
import com.webauthn4j.data.client.Origin;
import com.webauthn4j.data.client.challenge.DefaultChallenge;
import com.webauthn4j.test.EmulatorUtil;
import com.webauthn4j.test.authenticator.webauthn.WebAuthnAuthenticatorAdaptor;
import com.webauthn4j.test.client.ClientPlatform;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.auth.entities.PasskeyChallenge;
import tz.com.microfinace.auth.entities.StaffPasskey;
import tz.com.microfinace.auth.entities.User;
import tz.com.microfinace.auth.repositories.PasskeyChallengeRepository;
import tz.com.microfinace.auth.repositories.StaffPasskeyRepository;
import tz.com.microfinace.auth.repositories.UserRepository;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** A software authenticator registers a passkey and signs in with it, as a browser would. */
class PasskeysTest {
    static final String ORIGIN = "https://app.microfinance.example", RP = "app.microfinance.example";
    StaffPasskeyRepository keys = mock(StaffPasskeyRepository.class);
    PasskeyChallengeRepository challenges = mock(PasskeyChallengeRepository.class);
    UserRepository users = mock(UserRepository.class);
    List<StaffPasskey> stored = new ArrayList<>();
    List<PasskeyChallenge> open = new ArrayList<>();
    Passkeys passkeys;
    User user;
    AuthContext ctx;
    ClientPlatform browser = new ClientPlatform(new Origin(ORIGIN), new WebAuthnAuthenticatorAdaptor(EmulatorUtil.NONE_ATTESTATION_AUTHENTICATOR));
    Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
    Base64.Decoder b64d = Base64.getUrlDecoder();

    @BeforeEach
    void setUp() {
        user = User.builder().email("asha@mwanga.example").name("Asha").build();
        user.setId(UUID.randomUUID());
        ctx = new AuthContext(user.getId(), UUID.randomUUID(), null, "STAFF");
        when(users.findById(user.getId())).thenReturn(Optional.of(user));
        when(keys.save(any())).thenAnswer(i -> { StaffPasskey p = i.getArgument(0); if (p.getId() == null) { p.setId(UUID.randomUUID()); stored.add(p); } return p; });
        when(keys.findByUserId(any())).thenAnswer(i -> stored);
        when(keys.findByCredentialId(anyString())).thenAnswer(i -> stored.stream().filter(p -> p.getCredentialId().equals(i.getArgument(0))).findFirst());
        when(challenges.save(any())).thenAnswer(i -> { open.add(i.getArgument(0)); return i.getArgument(0); });
        when(challenges.findFirstByUserIdAndPurposeOrderByCreatedAtDesc(any(), anyString())).thenAnswer(i -> open.stream()
                .filter(c -> c.getPurpose().equals(i.getArgument(1))).reduce((a, b) -> b));
        doAnswer(i -> { open.removeIf(c -> c.getPurpose().equals(i.getArgument(1))); return null; }).when(challenges).deleteFor(any(), anyString());
        passkeys = new Passkeys(keys, challenges, users, RP, "Microfinance", ORIGIN);
    }

    @Test
    void aRegisteredPasskeySignsInOnceAndAReplayIsRefused() {
        Map<String, Object> options = passkeys.registrationOptions(ctx);
        PublicKeyCredentialCreationOptions create = new PublicKeyCredentialCreationOptions(new PublicKeyCredentialRpEntity(RP, "Microfinance"),
                new PublicKeyCredentialUserEntity(user.getId().toString().getBytes(StandardCharsets.UTF_8), user.getEmail(), "Asha"),
                new DefaultChallenge(b64d.decode((String) options.get("challenge"))),
                List.of(new PublicKeyCredentialParameters(PublicKeyCredentialType.PUBLIC_KEY, COSEAlgorithmIdentifier.ES256)), 60_000L, List.of(),
                new AuthenticatorSelectionCriteria(null, ResidentKeyRequirement.PREFERRED, UserVerificationRequirement.REQUIRED), AttestationConveyancePreference.NONE, null);
        PublicKeyCredential<AuthenticatorAttestationResponse, ?> created = browser.create(create);
        StaffPasskey saved = passkeys.register(new Passkeys.Registration(b64.encodeToString(created.getResponse().getClientDataJSON()),
                b64.encodeToString(created.getResponse().getAttestationObject()), null, "Phone"), ctx);
        assertThat(saved.getCredentialId()).isEqualTo(b64.encodeToString(created.getRawId()));

        String assertion = signIn("MFA");
        assertThat(passkeys.verifyAssertion(user.getId(), Passkeys.MFA, assertion)).isTrue();
        assertThat(passkeys.verifyAssertion(user.getId(), Passkeys.MFA, assertion)).as("challenge used up").isFalse();
    }

    @Test
    void anAssertionForAnotherPurposeOrAWrongChallengeIsRefused() {
        aRegisteredPasskeySignsInOnceAndAReplayIsRefused();
        String forStepUp = signIn("STEP_UP");
        passkeys.assertionOptions(user.getId(), Passkeys.MFA); // a fresh MFA challenge, not the one signed
        assertThat(passkeys.verifyAssertion(user.getId(), Passkeys.MFA, forStepUp)).isFalse();
    }

    private String signIn(String purpose) {
        Map<String, Object> options = passkeys.assertionOptions(user.getId(), purpose);
        PublicKeyCredentialRequestOptions get = new PublicKeyCredentialRequestOptions(new DefaultChallenge(b64d.decode((String) options.get("challenge"))), 60_000L, RP,
                stored.stream().map(p -> new PublicKeyCredentialDescriptor(PublicKeyCredentialType.PUBLIC_KEY, b64d.decode(p.getCredentialId()), null)).toList(),
                UserVerificationRequirement.REQUIRED, null);
        PublicKeyCredential<AuthenticatorAssertionResponse, ?> a = browser.get(get);
        return "{\"credentialId\":\"" + b64.encodeToString(a.getRawId()) + "\",\"clientDataJSON\":\"" + b64.encodeToString(a.getResponse().getClientDataJSON())
                + "\",\"authenticatorData\":\"" + b64.encodeToString(a.getResponse().getAuthenticatorData()) + "\",\"signature\":\""
                + b64.encodeToString(a.getResponse().getSignature()) + "\"}";
    }
}
