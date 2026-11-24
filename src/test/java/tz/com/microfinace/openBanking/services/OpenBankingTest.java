package tz.com.microfinace.openBanking.services;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.openBanking.entities.*;
import tz.com.microfinace.openBanking.repositories.*;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.selfService.entities.CustomerCredential;
import tz.com.microfinace.selfService.services.CustomerAuthService;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class OpenBankingTest {
    static final String ISSUER = "https://ob.example/api/public/openbanking/v1";
    static final JsonMapper JSON = JsonMapper.builder().build();
    final UUID tenantId = UUID.randomUUID(), customer = UUID.randomUUID(), userId = UUID.randomUUID(), account = UUID.randomUUID(), other = UUID.randomUUID();
    final Map<UUID, ApiPartner> partners = new LinkedHashMap<>();
    final Map<UUID, ApiClient> clients = new LinkedHashMap<>();
    final Map<UUID, AuthRequest> requests = new LinkedHashMap<>();
    final Map<UUID, ObConsent> consents = new LinkedHashMap<>();
    final Map<UUID, ObToken> tokens = new LinkedHashMap<>();
    final Map<UUID, UsedJti> jtis = new LinkedHashMap<>();
    final AuthContext customerCtx = new AuthContext(userId, tenantId, null, "CUSTOMER"), platform1 = new AuthContext(UUID.randomUUID(), null, null, "SUPER_ADMIN"),
            platform2 = new AuthContext(UUID.randomUUID(), null, null, "SUPER_ADMIN");

    final ApiPartnerRepository partnerRepo = mock(ApiPartnerRepository.class);
    final ApiClientRepository clientRepo = mock(ApiClientRepository.class);
    final AuthRequestRepository requestRepo = mock(AuthRequestRepository.class);
    final ObConsentRepository consentRepo = mock(ObConsentRepository.class);
    final ObTokenRepository tokenRepo = mock(ObTokenRepository.class);
    final UsedJtiRepository jtiRepo = mock(UsedJtiRepository.class);
    final TenantService tenants = mock(TenantService.class);
    final CustomerAuthService customerAuth = mock(CustomerAuthService.class);
    final LoanPortfolio loans = mock(LoanPortfolio.class);
    final SavingsDirectory savings = mock(SavingsDirectory.class);
    final Webhooks webhooks = spy(new Webhooks("test-key"));
    final AuthorizationServer as;
    final PartnerService partnerService;
    final KeyPair clientKey = ec(), dpopKey = ec(), otherKey = ec();

    OpenBankingTest() {
        stub(partnerRepo, partners);
        stub(clientRepo, clients);
        when(clientRepo.findByClientId(any())).thenAnswer(i -> clients.values().stream().filter(c -> c.getClientId().equals(i.getArgument(0))).findFirst());
        when(clientRepo.findByPartnerIdOrderByCreatedAt(any())).thenAnswer(i -> clients.values().stream().filter(c -> c.getPartnerId().equals(i.getArgument(0))).toList());
        stub(requestRepo, requests);
        when(requestRepo.findByRequestUri(any())).thenAnswer(i -> requests.values().stream().filter(r -> r.getRequestUri().equals(i.getArgument(0))).findFirst());
        when(requestRepo.findByCodeHash(any())).thenAnswer(i -> requests.values().stream().filter(r -> i.getArgument(0).equals(r.getCodeHash())).findFirst());
        stub(consentRepo, consents);
        when(consentRepo.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(consents.get(i.getArgument(0))));
        stub(tokenRepo, tokens);
        when(tokenRepo.findByTokenHash(any())).thenAnswer(i -> tokens.values().stream().filter(t -> t.getTokenHash().equals(i.getArgument(0))).findFirst());
        when(tokenRepo.findByConsentIdAndRevokedAtIsNull(any())).thenAnswer(i -> tokens.values().stream().filter(t -> t.getConsentId().equals(i.getArgument(0)) && t.getRevokedAt() == null).toList());
        stub(jtiRepo, jtis);
        when(jtiRepo.existsByJtiKey(any())).thenAnswer(i -> jtis.values().stream().anyMatch(j -> j.getJtiKey().equals(i.getArgument(0))));
        when(tenants.activeIdByCode("sandbox")).thenReturn(Optional.of(tenantId));
        CustomerCredential cred = new CustomerCredential();
        cred.setTenantId(tenantId);
        cred.setCustomerId(customer);
        cred.setUserId(userId);
        when(customerAuth.credentialOf(userId)).thenReturn(cred);
        when(savings.openAccountsOfCustomers(eq(tenantId), any())).thenReturn(List.of(new SavingsDirectory.AccountSummary(account, "SA-1234", customer, "TZS", new BigDecimal("50000")),
                new SavingsDirectory.AccountSummary(other, "SA-9999", customer, "TZS", BigDecimal.ONE)));
        when(loans.activeSummaries(eq(tenantId), any())).thenReturn(List.of());
        doReturn(true).when(webhooks).send(any(), any(), any());
        as = new AuthorizationServer(clientRepo, requestRepo, consentRepo, tokenRepo, jtiRepo, tenants, customerAuth, loans, savings, webhooks, ISSUER, "sandbox");
        partnerService = new PartnerService(partnerRepo, clientRepo, mock(ApiDeprecationRepository.class), mock(ObAccessLogRepository.class), webhooks);
    }

    // ---------------------------------------------------------------- JOSE helpers (what a partner's library does)

    static KeyPair ec() {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
            g.initialize(new ECGenParameterSpec("secp256r1"));
            return g.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static Map<String, Object> jwk(KeyPair k, String kid) {
        ECPublicKey p = (ECPublicKey) k.getPublic();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kty", "EC");
        m.put("crv", "P-256");
        m.put("x", b64(fixed(p.getW().getAffineX().toByteArray())));
        m.put("y", b64(fixed(p.getW().getAffineY().toByteArray())));
        if (kid != null) m.put("kid", kid);
        return m;
    }

    static byte[] fixed(byte[] b) {
        byte[] out = new byte[32];
        System.arraycopy(b, Math.max(0, b.length - 32), out, Math.max(0, 32 - b.length), Math.min(32, b.length));
        return out;
    }

    static String b64(byte[] b) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    static String jws(KeyPair k, Map<String, Object> header, Map<String, Object> claims) {
        try {
            String input = b64(JSON.writeValueAsString(header).getBytes(StandardCharsets.UTF_8)) + "." + b64(JSON.writeValueAsString(claims).getBytes(StandardCharsets.UTF_8));
            Signature s = Signature.getInstance("SHA256withECDSAinP1363Format");
            s.initSign(k.getPrivate());
            s.update(input.getBytes(StandardCharsets.US_ASCII));
            return input + "." + b64(s.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    String assertion(String clientId, String endpoint) {
        long now = System.currentTimeMillis() / 1000;
        return jws(clientKey, Map.of("alg", "ES256", "kid", "k1"), Map.of("iss", clientId, "sub", clientId, "aud", ISSUER, "jti", UUID.randomUUID().toString(), "iat", now, "exp", now + 60));
    }

    String dpop(KeyPair k, String method, String url, String token) {
        Map<String, Object> c = new HashMap<>(Map.of("htm", method, "htu", url, "iat", System.currentTimeMillis() / 1000, "jti", UUID.randomUUID().toString()));
        if (token != null) c.put("ath", Jose.sha256b64(token));
        return jws(k, Map.of("alg", "ES256", "typ", "dpop+jwt", "jwk", jwk(k, null)), c);
    }

    private String register() {
        ApiPartner p = partnerService.apply(new PartnerService.Application("Hesabu Budget App", "dev@hesabu.example", "https://hesabu.example", "TZ", "Budgeting"));
        partnerService.admitToSandbox(p.getId(), "Licensed PSP; directors screened", "CTR-2026-7", platform1);
        PartnerService.Registered r = partnerService.register(p.getId(), new PartnerService.ClientRequest("Hesabu", ApiClient.Environment.SANDBOX,
                JSON.writeValueAsString(Map.of("keys", List.of(jwk(clientKey, "k1")))), List.of("https://hesabu.example/cb"), List.of("accounts:read", "balances:read"),
                "https://hesabu.example/hooks"), platform1);
        assertThat(r.webhookSecret()).hasSize(64);
        return r.client().getClientId();
    }

    @Test
    void theFullFapiFlowIssuesDpopBoundTokensThatTheConsentAndScopesLimit() {
        String clientId = register();
        String verifier = Jose.random(40), challenge = Jose.sha256b64(verifier);
        Map<String, String> par = new HashMap<>(Map.of("client_id", clientId, "response_type", "code", "redirect_uri", "https://hesabu.example/cb", "scope", "accounts:read balances:read",
                "code_challenge", challenge, "code_challenge_method", "S256", "institution", "sandbox", "state", "xyz",
                "client_assertion_type", AuthorizationServer.ASSERTION_TYPE));
        par.put("client_assertion", assertion(clientId, ISSUER + "/par"));
        Map<String, String> plain = new HashMap<>(par);
        plain.put("code_challenge_method", "plain");
        plain.put("client_assertion", assertion(clientId, ISSUER + "/par"));
        assertThatThrownBy(() -> as.par(plain)).hasMessageContaining("PKCE with S256");
        Map<String, String> wide = new HashMap<>(par);
        wide.put("scope", "accounts:read transactions:read");
        wide.put("client_assertion", assertion(clientId, ISSUER + "/par"));
        assertThatThrownBy(() -> as.par(wide)).hasMessageContaining("invalid_scope");
        String uri = as.par(par).request_uri();
        assertThatThrownBy(() -> as.par(par)).as("the client assertion cannot be replayed").hasMessageContaining("replayed jti");

        assertThat(as.screen(uri, customerCtx).clientName()).isEqualTo("Hesabu");
        String redirect = as.decide(uri, true, List.of(account), "4826", customerCtx).redirectTo();
        verify(customerAuth).checkPin(any(), eq("4826"));
        assertThat(redirect).startsWith("https://hesabu.example/cb?code=").contains("state=xyz").contains("iss=");
        String code = redirect.replaceAll(".*code=([^&]+).*", "$1");

        Map<String, String> bad = new HashMap<>(Map.of("grant_type", "authorization_code", "code", code, "redirect_uri", "https://hesabu.example/cb", "code_verifier", "wrong",
                "client_assertion_type", AuthorizationServer.ASSERTION_TYPE, "client_assertion", assertion(clientId, ISSUER + "/token")));
        assertThatThrownBy(() -> as.token(bad, dpop(dpopKey, "POST", ISSUER + "/token", null))).hasMessageContaining("PKCE");
        Map<String, String> tok = new HashMap<>(bad);
        tok.put("code_verifier", verifier);
        tok.put("client_assertion", assertion(clientId, ISSUER + "/token"));
        assertThatThrownBy(() -> as.token(tok, null)).hasMessageContaining("DPoP proof is required");
        tok.put("client_assertion", assertion(clientId, ISSUER + "/token"));
        AuthorizationServer.TokenResponse t = as.token(tok, dpop(dpopKey, "POST", ISSUER + "/token", null));
        assertThat(t.token_type()).isEqualTo("DPoP");
        assertThat(t.expires_in()).isEqualTo(300);

        String auth = "DPoP " + t.access_token();
        AuthorizationServer.Access a = as.access(auth, dpop(dpopKey, "GET", ISSUER + "/accounts", t.access_token()), "GET", "/accounts", "accounts:read");
        assertThat(a.covers(account)).isTrue();
        assertThat(a.covers(other)).as("only what the customer chose").isFalse();
        assertThatThrownBy(() -> as.access(auth, dpop(otherKey, "GET", ISSUER + "/accounts", t.access_token()), "GET", "/accounts", "accounts:read"))
                .as("a stolen token is useless without the key").hasMessageContaining("bound to another key");
        String proof = dpop(dpopKey, "GET", ISSUER + "/accounts", t.access_token());
        as.access(auth, proof, "GET", "/accounts", "accounts:read");
        assertThatThrownBy(() -> as.access(auth, proof, "GET", "/accounts", "accounts:read")).hasMessageContaining("replayed jti");
        assertThatThrownBy(() -> as.access(auth, dpop(dpopKey, "GET", ISSUER + "/accounts/x/transactions", t.access_token()), "GET", "/accounts/x/transactions",
                "transactions:read")).hasMessageContaining("insufficient_scope");

        Map<String, String> refresh = new HashMap<>(Map.of("grant_type", "refresh_token", "refresh_token", t.refresh_token(), "client_assertion_type", AuthorizationServer.ASSERTION_TYPE,
                "client_assertion", assertion(clientId, ISSUER + "/token")));
        AuthorizationServer.TokenResponse t2 = as.token(refresh, dpop(dpopKey, "POST", ISSUER + "/token", null));
        refresh.put("client_assertion", assertion(clientId, ISSUER + "/token"));
        assertThatThrownBy(() -> as.token(refresh, dpop(dpopKey, "POST", ISSUER + "/token", null))).as("refresh tokens rotate").hasMessageContaining("not valid");

        ObConsent consent = consents.values().iterator().next();
        as.revoke(consent, "CUSTOMER");
        verify(webhooks).send(any(), eq("consent.revoked"), any());
        assertThatThrownBy(() -> as.access("DPoP " + t2.access_token(), dpop(dpopKey, "GET", ISSUER + "/accounts", t2.access_token()), "GET", "/accounts", "accounts:read"))
                .hasMessageContaining("expired or revoked");
    }

    @Test
    void aMerchantSignsInAsItselfWithClientCredentialsForCheckoutsOnly() {
        ApiPartner p = partnerService.apply(new PartnerService.Application("Duka Online", "dev@duka.example", "https://duka.example", "TZ", "BNPL at checkout"));
        partnerService.admitToSandbox(p.getId(), "Registered merchant; directors screened", "CTR-2026-9", platform1);
        String clientId = partnerService.register(p.getId(), new PartnerService.ClientRequest("Duka checkout", ApiClient.Environment.SANDBOX,
                JSON.writeValueAsString(Map.of("keys", List.of(jwk(clientKey, "k1")))), null, List.of("bnpl:merchant"), "https://duka.example/hooks"), platform1)
                .client().getClientId();
        Map<String, String> wide = new HashMap<>(Map.of("grant_type", "client_credentials", "scope", "bnpl:merchant accounts:read",
                "client_assertion_type", AuthorizationServer.ASSERTION_TYPE, "client_assertion", assertion(clientId, ISSUER + "/token")));
        assertThatThrownBy(() -> as.token(wide, dpop(dpopKey, "POST", ISSUER + "/token", null))).as("no customer data without consent").hasMessageContaining("invalid_scope");
        Map<String, String> cc = new HashMap<>(Map.of("grant_type", "client_credentials", "scope", "bnpl:merchant",
                "client_assertion_type", AuthorizationServer.ASSERTION_TYPE, "client_assertion", assertion(clientId, ISSUER + "/token")));
        AuthorizationServer.TokenResponse t = as.token(cc, dpop(dpopKey, "POST", ISSUER + "/token", null));
        assertThat(t.refresh_token()).isNull();
        assertThat(t.consent_id()).isNull();

        String url = as.publicUrl("/api/public/bnpl/v1/sandbox/checkouts");
        assertThat(url).isEqualTo("https://ob.example/api/public/bnpl/v1/sandbox/checkouts");
        ApiClient client = as.clientAccess("DPoP " + t.access_token(), dpop(dpopKey, "POST", url, t.access_token()), "POST", url, "bnpl:merchant");
        assertThat(client.getClientId()).isEqualTo(clientId);
        assertThatThrownBy(() -> as.clientAccess("DPoP " + t.access_token(), dpop(otherKey, "POST", url, t.access_token()), "POST", url, "bnpl:merchant"))
                .hasMessageContaining("bound to another key");
        assertThatThrownBy(() -> as.access("DPoP " + t.access_token(), dpop(dpopKey, "GET", ISSUER + "/accounts", t.access_token()), "GET", "/accounts", "accounts:read"))
                .as("a merchant token reads no customer's accounts").hasMessageContaining("does not act for a customer");
        as.requireEnvironment(client, "sandbox");
        assertThatThrownBy(() -> as.requireEnvironment(client, "upendo")).hasMessageContaining("sandbox institutions only");
    }

    @Test
    void aPartnerGoesToProductionOnlyAfterConformanceAndASecondApprover() {
        String clientId = register();
        ApiClient c = clients.values().iterator().next();
        UUID partner = c.getPartnerId();
        assertThatThrownBy(() -> partnerService.promote(partner, platform2)).hasMessageContaining("No sandbox client");
        PartnerService.Conformance first = partnerService.conformance(clientId, platform1);
        assertThat(first.passed()).isFalse();
        assertThat(first.checks()).anySatisfy(x -> assertThat(x).startsWith("FAIL a PAR"));
        c.setLastTokenAt(LocalDateTime.now());
        assertThat(partnerService.conformance(clientId, platform1).passed()).isTrue();
        assertThatThrownBy(() -> partnerService.register(partner, new PartnerService.ClientRequest("x", ApiClient.Environment.PRODUCTION, c.getJwks(), List.of("https://h/cb"),
                List.of("accounts:read"), null), platform1)).hasMessageContaining("promoted");
        assertThatThrownBy(() -> partnerService.promote(partner, platform1)).hasMessage("You cannot approve a change you made");
        assertThat(partnerService.promote(partner, platform2).getStatus()).isEqualTo(ApiPartner.Status.PRODUCTION);
        Map<String, Object> privateJwk = new HashMap<>(jwk(clientKey, "k1"));
        privateJwk.put("d", "secret");
        assertThatThrownBy(() -> partnerService.register(partner, new PartnerService.ClientRequest("x", ApiClient.Environment.PRODUCTION,
                JSON.writeValueAsString(Map.of("keys", List.of(privateJwk))), List.of("https://h/cb"), List.of("accounts:read"), null), platform1)).hasMessageContaining("private key");
    }

    @SuppressWarnings("unchecked")
    static <T extends BaseEntity<UUID>> void stub(org.springframework.data.jpa.repository.JpaRepository<T, UUID> repo, Map<UUID, T> map) {
        when(repo.save(any())).thenAnswer(inv -> {
            T e = inv.getArgument(0);
            if (e.getId() == null) e.setId(UUID.randomUUID());
            if (e.getCreatedAt() == null) e.setCreatedAt(LocalDateTime.now().plusNanos(map.size() * 1000L));
            map.put(e.getId(), e);
            return e;
        });
        when(repo.findById(any())).thenAnswer(inv -> Optional.ofNullable(map.get(inv.getArgument(0))));
    }
}
