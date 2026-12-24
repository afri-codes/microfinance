package tz.com.microfinace.auth.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import com.webauthn4j.WebAuthnManager;
import com.webauthn4j.converter.AttestedCredentialDataConverter;
import com.webauthn4j.converter.util.ObjectConverter;
import com.webauthn4j.credential.CredentialRecordImpl;
import com.webauthn4j.data.*;
import com.webauthn4j.data.attestation.authenticator.AttestedCredentialData;
import com.webauthn4j.data.attestation.statement.COSEAlgorithmIdentifier;
import com.webauthn4j.data.attestation.statement.NoneAttestationStatement;
import com.webauthn4j.data.client.Origin;
import com.webauthn4j.data.client.challenge.DefaultChallenge;
import com.webauthn4j.server.ServerProperty;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.entities.PasskeyChallenge;
import tz.com.microfinace.auth.entities.StaffPasskey;
import tz.com.microfinace.auth.entities.User;
import tz.com.microfinace.auth.repositories.PasskeyChallengeRepository;
import tz.com.microfinace.auth.repositories.StaffPasskeyRepository;
import tz.com.microfinace.auth.repositories.UserRepository;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Staff passkeys (BP-52 "passkey enrolment at joining"; WebAuthn). A signed-in user registers a passkey (fingerprint,
 * face or security key) on {@code security.passkey.rp-id}; afterwards a passkey assertion is accepted as the second
 * factor at sign-in and as step-up re-authentication. Each ceremony uses a one-time challenge; a sign count that does
 * not increase (a cloned authenticator) is refused.
 */
@Slf4j
@Service
public class Passkeys {
    public static final String REGISTER = "REGISTER", MFA = "MFA", STEP_UP = "STEP_UP";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder B64URL = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64URL_DEC = Base64.getUrlDecoder();

    private final StaffPasskeyRepository passkeyRepository;
    private final PasskeyChallengeRepository challengeRepository;
    private final UserRepository userRepository;
    private final WebAuthnManager webAuthn = WebAuthnManager.createNonStrictWebAuthnManager();
    private final AttestedCredentialDataConverter credentialConverter = new AttestedCredentialDataConverter(new ObjectConverter());
    private final JsonMapper json = JsonMapper.builder().build();
    private final String rpId;
    private final String rpName;
    private final Set<Origin> origins;

    public Passkeys(StaffPasskeyRepository passkeyRepository, PasskeyChallengeRepository challengeRepository, UserRepository userRepository,
                    @Value("${security.passkey.rp-id:localhost}") String rpId, @Value("${security.passkey.rp-name:Microfinance}") String rpName,
                    @Value("${security.passkey.origins:http://localhost:4200}") String origins) {
        this.passkeyRepository = passkeyRepository;
        this.challengeRepository = challengeRepository;
        this.userRepository = userRepository;
        this.rpId = rpId;
        this.rpName = rpName;
        Set<Origin> o = new HashSet<>();
        for (String s : origins.split(",")) if (!s.isBlank()) o.add(new Origin(s.trim()));
        this.origins = o;
    }

    public boolean has(UUID userId) {
        return !passkeyRepository.findByUserId(userId).isEmpty();
    }

    // ---------------------------------------------------------------- registration

    /** PublicKeyCredentialCreationOptions for navigator.credentials.create(). */
    @Transactional
    public Map<String, Object> registrationOptions(AuthContext ctx) {
        User user = userRepository.findById(ctx.userId()).orElseThrow(() -> new AfriException("User not found", ResponseEnum.NOT_FOUND));
        String challenge = newChallenge(user.getId(), REGISTER);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("challenge", challenge);
        out.put("rp", Map.of("id", rpId, "name", rpName));
        out.put("user", Map.of("id", B64URL.encodeToString(user.getId().toString().getBytes(StandardCharsets.UTF_8)), "name", user.getEmail(),
                "displayName", user.getName() == null ? user.getEmail() : user.getName()));
        out.put("pubKeyCredParams", List.of(Map.of("type", "public-key", "alg", -7), Map.of("type", "public-key", "alg", -257)));
        out.put("authenticatorSelection", Map.of("residentKey", "preferred", "userVerification", "required"));
        out.put("attestation", "none");
        out.put("timeout", 300_000);
        out.put("excludeCredentials", passkeyRepository.findByUserId(user.getId()).stream().map(p -> Map.of("type", "public-key", "id", p.getCredentialId())).toList());
        return out;
    }

    public record Registration(String clientDataJSON, String attestationObject, List<String> transports, String name) {
    }

    @Transactional(noRollbackFor = AfriException.class)
    public StaffPasskey register(Registration r, AuthContext ctx) {
        if (r == null || r.clientDataJSON() == null || r.attestationObject() == null) throw new AfriException("Give the authenticator's response", ResponseEnum.VALIDATION_ERROR);
        String challenge = takeChallenge(ctx.userId(), REGISTER);
        RegistrationData data;
        try {
            RegistrationRequest request = new RegistrationRequest(B64URL_DEC.decode(r.attestationObject()), B64URL_DEC.decode(r.clientDataJSON()),
                    r.transports() == null ? null : new HashSet<>(r.transports()));
            RegistrationParameters params = new RegistrationParameters(new ServerProperty(origins, rpId, new DefaultChallenge(B64URL_DEC.decode(challenge))),
                    List.of(new PublicKeyCredentialParameters(PublicKeyCredentialType.PUBLIC_KEY, COSEAlgorithmIdentifier.ES256),
                            new PublicKeyCredentialParameters(PublicKeyCredentialType.PUBLIC_KEY, COSEAlgorithmIdentifier.RS256)), true, true);
            data = webAuthn.verify(request, params);
        } catch (RuntimeException e) {
            log.warn("Passkey registration of user {} refused: {}", ctx.userId(), e.getMessage());
            throw new AfriException("The passkey could not be verified: " + e.getMessage(), ResponseEnum.VALIDATION_ERROR);
        }
        AttestedCredentialData credential = data.getAttestationObject().getAuthenticatorData().getAttestedCredentialData();
        String credentialId = B64URL.encodeToString(credential.getCredentialId());
        if (passkeyRepository.findByCredentialId(credentialId).isPresent()) throw new AfriException("This passkey is already registered", ResponseEnum.VALIDATION_ERROR);
        StaffPasskey p = new StaffPasskey();
        p.setUserId(ctx.userId());
        p.setCredentialId(credentialId);
        p.setCredentialData(Base64.getEncoder().encodeToString(credentialConverter.convert(credential)));
        p.setSignCount(data.getAttestationObject().getAuthenticatorData().getSignCount());
        p.setName(r.name() == null || r.name().isBlank() ? "Passkey" : r.name().trim());
        p.setCreatedBy(ctx.userId());
        log.info("Passkey {} registered for user {}", p.getName(), ctx.userId());
        return passkeyRepository.save(p);
    }

    @Transactional
    public void remove(UUID passkeyId, AuthContext ctx) {
        StaffPasskey p = passkeyRepository.findById(passkeyId).filter(x -> x.getUserId().equals(ctx.userId()))
                .orElseThrow(() -> new AfriException("Passkey not found", ResponseEnum.NOT_FOUND));
        passkeyRepository.delete(p);
    }

    @Transactional(readOnly = true)
    public List<StaffPasskey> mine(AuthContext ctx) {
        return passkeyRepository.findByUserId(ctx.userId());
    }

    // ---------------------------------------------------------------- assertion (MFA, step-up)

    /** PublicKeyCredentialRequestOptions for navigator.credentials.get(). */
    @Transactional
    public Map<String, Object> assertionOptions(UUID userId, String purpose) {
        List<StaffPasskey> keys = passkeyRepository.findByUserId(userId);
        if (keys.isEmpty()) throw new AfriException("No passkey is registered for this account", ResponseEnum.VALIDATION_ERROR);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("challenge", newChallenge(userId, purpose));
        out.put("rpId", rpId);
        out.put("userVerification", "required");
        out.put("timeout", 300_000);
        out.put("allowCredentials", keys.stream().map(p -> Map.of("type", "public-key", "id", p.getCredentialId())).toList());
        return out;
    }

    /**
     * Checks an assertion (JSON: credentialId, clientDataJSON, authenticatorData, signature, userHandle; base64url) for the
     * user and purpose. True when valid; the challenge is used up either way.
     */
    @Transactional(noRollbackFor = AfriException.class)
    public boolean verifyAssertion(UUID userId, String purpose, String assertionJson) {
        String challenge;
        try {
            challenge = takeChallenge(userId, purpose);
        } catch (AfriException e) {
            return false;
        }
        try {
            JsonNode a = json.readTree(assertionJson);
            String credentialId = a.path("credentialId").asText();
            StaffPasskey p = passkeyRepository.findByCredentialId(credentialId).filter(x -> x.getUserId().equals(userId)).orElse(null);
            if (p == null) return false;
            AttestedCredentialData credential = credentialConverter.convert(Base64.getDecoder().decode(p.getCredentialData()));
            CredentialRecordImpl record = new CredentialRecordImpl(new NoneAttestationStatement(), null, null, null, p.getSignCount(), credential, null, null, null, null);
            AuthenticationRequest request = new AuthenticationRequest(B64URL_DEC.decode(credentialId),
                    a.path("userHandle").asText("").isEmpty() ? null : B64URL_DEC.decode(a.path("userHandle").asText()),
                    B64URL_DEC.decode(a.path("authenticatorData").asText()), B64URL_DEC.decode(a.path("clientDataJSON").asText()), null,
                    B64URL_DEC.decode(a.path("signature").asText()));
            AuthenticationParameters params = new AuthenticationParameters(new ServerProperty(origins, rpId, new DefaultChallenge(B64URL_DEC.decode(challenge))),
                    record, List.of(B64URL_DEC.decode(credentialId)), true, true);
            AuthenticationData data = webAuthn.verify(webAuthn.parse(request), params);
            long count = data.getAuthenticatorData().getSignCount();
            if (count != 0 && count <= p.getSignCount()) {
                log.warn("PASSKEY_CLONE_SUSPECTED user {} passkey {}: sign count {} after {}", userId, p.getId(), count, p.getSignCount());
                return false;
            }
            p.setSignCount(count);
            p.setLastUsedAt(LocalDateTime.now());
            passkeyRepository.save(p);
            return true;
        } catch (RuntimeException e) {
            log.warn("Passkey assertion of user {} refused: {}", userId, e.getMessage());
            return false;
        }
    }

    @Scheduled(cron = "${security.passkey.cleanup-cron:0 41 * * * *}")
    @SchedulerLock(name = "passkeyCleanup", lockAtMostFor = "PT5M")
    @Transactional
    public void deleteExpired() {
        challengeRepository.deleteExpired(LocalDateTime.now().minusMinutes(10));
    }

    private String newChallenge(UUID userId, String purpose) {
        challengeRepository.deleteFor(userId, purpose);
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        PasskeyChallenge c = new PasskeyChallenge();
        c.setUserId(userId);
        c.setPurpose(purpose);
        c.setChallenge(B64URL.encodeToString(b));
        c.setExpiresAt(LocalDateTime.now().plusMinutes(5));
        challengeRepository.save(c);
        return c.getChallenge();
    }

    private String takeChallenge(UUID userId, String purpose) {
        PasskeyChallenge c = challengeRepository.findFirstByUserIdAndPurposeOrderByCreatedAtDesc(userId, purpose)
                .filter(x -> x.getExpiresAt().isAfter(LocalDateTime.now())).orElseThrow(() -> new AfriException("The passkey request expired; start again",
                        ResponseEnum.VALIDATION_ERROR));
        challengeRepository.deleteFor(userId, purpose);
        return c.getChallenge();
    }
}
