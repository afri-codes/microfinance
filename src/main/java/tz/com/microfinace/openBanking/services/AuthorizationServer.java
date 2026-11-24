package tz.com.microfinace.openBanking.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.SecureTokens;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.openBanking.entities.*;
import tz.com.microfinace.openBanking.repositories.*;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.selfService.entities.CustomerCredential;
import tz.com.microfinace.selfService.services.CustomerAuthService;
import tz.com.microfinace.tenant.services.TenantService;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * The open banking authorisation server (BP-60, FAPI 2.0 Security Profile): pushed authorisation requests
 * authenticated with private_key_jwt, PKCE (S256) always, the customer's approval in the institution's app (with the
 * PIN, choosing the accounts), and sender-constrained tokens bound to the client's DPoP key; every resource call is
 * checked against the token, the proof and the consent. Revoking a consent kills its tokens at once and tells the
 * partner by signed webhook.
 */
@Slf4j
@Service
public class AuthorizationServer {
    public static final Set<String> SCOPES = Set.of("accounts:read", "balances:read", "transactions:read", "loans:read", "origination:write");
    /** Scopes granted to the partner itself (client credentials, no customer consent): a BNPL merchant's checkouts (BP-69). */
    public static final Set<String> CLIENT_SCOPES = Set.of("bnpl:merchant", "remittances:partner", "cards:processor");
    /** Scopes that read a customer's accounts or loans: the customer chooses which ones to share. */
    static final Set<String> RESOURCE_SCOPES = Set.of("accounts:read", "balances:read", "transactions:read", "loans:read");
    static final String ASSERTION_TYPE = "urn:ietf:params:oauth:client-assertion-type:jwt-bearer";
    static final int PAR_SECONDS = 90, CODE_SECONDS = 60, ACCESS_SECONDS = 300, SKEW_SECONDS = 60, MAX_DAYS = 90;

    private final ApiClientRepository clientRepository;
    private final AuthRequestRepository requestRepository;
    private final ObConsentRepository consentRepository;
    private final ObTokenRepository tokenRepository;
    private final UsedJtiRepository jtiRepository;
    private final TenantService tenantService;
    private final CustomerAuthService customerAuth;
    private final LoanPortfolio loanPortfolio;
    private final SavingsDirectory savingsDirectory;
    private final Webhooks webhooks;
    private final String issuer;
    private final Set<String> sandboxInstitutions;

    public AuthorizationServer(ApiClientRepository clientRepository, AuthRequestRepository requestRepository, ObConsentRepository consentRepository,
                               ObTokenRepository tokenRepository, UsedJtiRepository jtiRepository, TenantService tenantService, CustomerAuthService customerAuth,
                               LoanPortfolio loanPortfolio, SavingsDirectory savingsDirectory, Webhooks webhooks,
                               @Value("${openbanking.issuer:http://localhost:8008/api/public/openbanking/v1}") String issuer,
                               @Value("${openbanking.sandbox-institutions:sandbox}") String sandboxInstitutions) {
        this.clientRepository = clientRepository;
        this.requestRepository = requestRepository;
        this.consentRepository = consentRepository;
        this.tokenRepository = tokenRepository;
        this.jtiRepository = jtiRepository;
        this.tenantService = tenantService;
        this.customerAuth = customerAuth;
        this.loanPortfolio = loanPortfolio;
        this.savingsDirectory = savingsDirectory;
        this.webhooks = webhooks;
        this.issuer = issuer.replaceAll("/+$", "");
        this.sandboxInstitutions = new HashSet<>(Arrays.stream(sandboxInstitutions.split(",")).map(s -> s.trim().toLowerCase(Locale.ROOT)).filter(s -> !s.isEmpty()).toList());
    }

    /** The full URL of a path on this server (a DPoP proof names it), e.g. the BNPL merchant API. */
    public String publicUrl(String path) {
        return issuer.replaceFirst("/api/public/openbanking/v1$", "") + path;
    }

    /** The active institution with this code. */
    public UUID institution(String code) {
        return tenantService.activeIdByCode(code == null ? "" : code.trim().toLowerCase(Locale.ROOT)).orElseThrow(() -> bad("invalid_request", "unknown institution"));
    }

    public String issuer() {
        return issuer;
    }

    public record ParResponse(String request_uri, int expires_in) {
    }

    public record TokenResponse(String access_token, String token_type, int expires_in, String refresh_token, String scope, String consent_id) {
    }

    public record ConsentScreen(String requestUri, String clientName, String environment, List<String> scopes, int durationDays,
                                List<LoanPortfolio.LoanSummary> loans, List<SavingsDirectory.AccountSummary> accounts) {
    }

    public record Decision(String redirectTo) {
    }

    /** What a resource call may see. */
    public record Access(ObConsent consent, ApiClient client) {
        public boolean covers(UUID resourceId) {
            return Arrays.asList(consent.getResourceIds().split(" ")).contains(resourceId.toString());
        }
    }

    // ---------------------------------------------------------------- client authentication (private_key_jwt)

    @Transactional
    public ApiClient authenticateClient(String assertionType, String assertion, String endpoint) {
        if (!ASSERTION_TYPE.equals(assertionType)) throw unauthorized("invalid_client", "client authentication is private_key_jwt");
        Jose.Jws jws;
        try {
            jws = Jose.parse(assertion);
        } catch (IllegalArgumentException e) {
            throw unauthorized("invalid_client", e.getMessage());
        }
        String clientId = jws.claim("iss");
        ApiClient client = clientId == null ? null : clientRepository.findByClientId(clientId).orElse(null);
        if (client == null || client.getStatus() != ApiClient.Status.ACTIVE || !clientId.equals(jws.claim("sub"))) throw unauthorized("invalid_client", "unknown client");
        Object aud = jws.claims().get("aud");
        boolean audOk = aud instanceof List<?> l ? l.contains(issuer) || l.contains(endpoint) : issuer.equals(aud) || endpoint.equals(aud);
        if (!audOk) throw unauthorized("invalid_client", "the assertion's audience is " + issuer);
        long now = System.currentTimeMillis() / 1000, exp = jws.longClaim("exp");
        if (exp < now || exp > now + 300 + SKEW_SECONDS) throw unauthorized("invalid_client", "the assertion is expired or lives too long");
        boolean signed = Jose.keys(client.getJwks()).stream()
                .filter(k -> jws.header().get("kid") == null || jws.header().get("kid").equals(k.get("kid"))).anyMatch(k -> Jose.verify(jws, k));
        if (!signed) throw unauthorized("invalid_client", "the assertion's signature does not match the client's keys");
        once("ca:" + clientId + ":" + jws.claim("jti"), exp);
        return client;
    }

    // ---------------------------------------------------------------- PAR (step 1)

    @Transactional
    public ParResponse par(Map<String, String> p) {
        ApiClient client = authenticateClient(p.get("client_assertion_type"), p.get("client_assertion"), issuer + "/par");
        if (p.get("client_id") != null && !client.getClientId().equals(p.get("client_id"))) throw bad("invalid_request", "client_id does not match the assertion");
        if (!"code".equals(p.get("response_type"))) throw bad("unsupported_response_type", "response_type is code");
        String redirect = p.get("redirect_uri");
        if (redirect == null || !Arrays.asList(client.getRedirectUris().split(" ")).contains(redirect)) throw bad("invalid_request", "redirect_uri is not registered");
        if (!"S256".equals(p.get("code_challenge_method")) || p.get("code_challenge") == null || p.get("code_challenge").length() < 43) {
            throw bad("invalid_request", "PKCE with S256 is required");
        }
        List<String> scopes = scopes(p.get("scope"));
        Set<String> allowed = new HashSet<>(Arrays.asList(client.getScopes().split(" ")));
        if (scopes.isEmpty() || !allowed.containsAll(scopes) || !SCOPES.containsAll(scopes)) throw bad("invalid_scope", "scopes allowed: " + client.getScopes());
        String institution = p.get("institution") == null ? "" : p.get("institution").trim().toLowerCase(Locale.ROOT);
        UUID tenantId = tenantService.activeIdByCode(institution).orElseThrow(() -> bad("invalid_request", "unknown institution"));
        boolean sandbox = sandboxInstitutions.contains(institution);
        if (client.getEnvironment() == ApiClient.Environment.SANDBOX && !sandbox) throw bad("unauthorized_client", "a sandbox client reaches sandbox institutions only");
        if (client.getEnvironment() == ApiClient.Environment.PRODUCTION && sandbox) throw bad("unauthorized_client", "a production client does not reach the sandbox");
        int days = p.get("duration_days") == null ? MAX_DAYS : Integer.parseInt(p.get("duration_days"));
        if (days < 1 || days > MAX_DAYS) throw bad("invalid_request", "consent lasts 1 to " + MAX_DAYS + " days");
        AuthRequest r = new AuthRequest();
        r.setRequestUri("urn:ietf:params:oauth:request_uri:" + Jose.random(24));
        r.setClientId(client.getClientId());
        r.setTenantId(tenantId);
        r.setRedirectUri(redirect);
        r.setScopes(String.join(" ", scopes));
        r.setState(p.get("state"));
        r.setCodeChallenge(p.get("code_challenge"));
        r.setDurationDays(days);
        r.setExpiresAt(LocalDateTime.now().plusSeconds(PAR_SECONDS));
        requestRepository.save(r);
        return new ParResponse(r.getRequestUri(), PAR_SECONDS);
    }

    // ---------------------------------------------------------------- the customer's approval (step 2)

    @Transactional(readOnly = true)
    public ConsentScreen screen(String requestUri, AuthContext ctx) {
        CustomerCredential c = customerAuth.credentialOf(ctx.userId());
        AuthRequest r = pending(requestUri, c);
        ApiClient client = clientRepository.findByClientId(r.getClientId()).orElseThrow();
        return new ConsentScreen(r.getRequestUri(), client.getName(), client.getEnvironment().name(), scopes(r.getScopes()), r.getDurationDays(),
                loanPortfolio.activeSummaries(c.getTenantId(), Set.of(c.getCustomerId())), savingsDirectory.openAccountsOfCustomers(c.getTenantId(), Set.of(c.getCustomerId())));
    }

    @Transactional(noRollbackFor = AfriException.class)
    public Decision decide(String requestUri, boolean approve, List<UUID> resourceIds, String pin, AuthContext ctx) {
        CustomerCredential c = customerAuth.credentialOf(ctx.userId());
        AuthRequest r = pending(requestUri, c);
        if (!approve) {
            r.setStatus(AuthRequest.Status.DECLINED);
            requestRepository.save(r);
            return new Decision(r.getRedirectUri() + "?error=access_denied" + param("state", r.getState()) + param("iss", issuer));
        }
        customerAuth.checkPin(c, pin);
        Set<UUID> mine = new HashSet<>();
        loanPortfolio.activeSummaries(c.getTenantId(), Set.of(c.getCustomerId())).forEach(l -> mine.add(l.loanId()));
        savingsDirectory.openAccountsOfCustomers(c.getTenantId(), Set.of(c.getCustomerId())).forEach(a -> mine.add(a.accountId()));
        boolean reads = scopes(r.getScopes()).stream().anyMatch(RESOURCE_SCOPES::contains); // origination alone shares no account
        if (resourceIds == null) resourceIds = List.of();
        if ((reads && resourceIds.isEmpty()) || !mine.containsAll(resourceIds)) throw new AfriException("Choose which of your accounts to share", ResponseEnum.VALIDATION_ERROR);
        ObConsent consent = new ObConsent();
        consent.setConsentNo("OBC-" + Jose.random(9).toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "X"));
        consent.setTenantId(c.getTenantId());
        consent.setCustomerId(c.getCustomerId());
        consent.setClientId(r.getClientId());
        consent.setScopes(r.getScopes());
        consent.setResourceIds(String.join(" ", resourceIds.stream().map(UUID::toString).toList()));
        consent.setExpiresAt(LocalDateTime.now().plusDays(r.getDurationDays()));
        consentRepository.save(consent);
        String code = Jose.random(32);
        r.setStatus(AuthRequest.Status.APPROVED);
        r.setCustomerId(c.getCustomerId());
        r.setConsentId(consent.getId());
        r.setCodeHash(SecureTokens.hash(code));
        r.setCodeExpiresAt(LocalDateTime.now().plusSeconds(CODE_SECONDS));
        requestRepository.save(r);
        log.info("OB_CONSENT_GRANTED {} to {} by customer {}: {} on {} resources", consent.getConsentNo(), r.getClientId(), c.getCustomerId(), r.getScopes(), resourceIds.size());
        return new Decision(r.getRedirectUri() + "?code=" + code + param("state", r.getState()) + param("iss", issuer));
    }

    private AuthRequest pending(String requestUri, CustomerCredential c) {
        AuthRequest r = requestRepository.findByRequestUri(requestUri).orElseThrow(() -> new AfriException("The request has expired; start again from the app", ResponseEnum.NOT_FOUND));
        if (r.getStatus() != AuthRequest.Status.PENDING || r.getExpiresAt().isBefore(LocalDateTime.now())) throw new AfriException("The request has expired; start again from the app", ResponseEnum.VALIDATION_ERROR);
        if (!r.getTenantId().equals(c.getTenantId())) throw new AfriException("The request is for another institution", ResponseEnum.FORBIDDEN);
        return r;
    }

    // ---------------------------------------------------------------- tokens (step 3)

    @Transactional
    public TokenResponse token(Map<String, String> p, String dpop) {
        ApiClient client = authenticateClient(p.get("client_assertion_type"), p.get("client_assertion"), issuer + "/token");
        String jkt = proof(dpop, "POST", issuer + "/token", null);
        if ("client_credentials".equals(p.get("grant_type"))) return clientToken(client, p.get("scope"), jkt);
        ObConsent consent;
        if ("authorization_code".equals(p.get("grant_type"))) {
            AuthRequest r = requestRepository.findByCodeHash(SecureTokens.hash(Objects.toString(p.get("code"), ""))).orElseThrow(() -> bad("invalid_grant", "unknown code"));
            if (r.getStatus() != AuthRequest.Status.APPROVED || r.getCodeExpiresAt().isBefore(LocalDateTime.now())) throw bad("invalid_grant", "the code is used or expired");
            if (!r.getClientId().equals(client.getClientId()) || !r.getRedirectUri().equals(p.get("redirect_uri"))) throw bad("invalid_grant", "the code was issued to another client or redirect");
            if (p.get("code_verifier") == null || !Jose.sha256b64(p.get("code_verifier")).equals(r.getCodeChallenge())) throw bad("invalid_grant", "PKCE verification failed");
            r.setStatus(AuthRequest.Status.USED);
            requestRepository.save(r);
            consent = consentRepository.findById(r.getConsentId()).orElseThrow();
        } else if ("refresh_token".equals(p.get("grant_type"))) {
            ObToken old = tokenRepository.findByTokenHash(SecureTokens.hash(Objects.toString(p.get("refresh_token"), ""))).orElseThrow(() -> bad("invalid_grant", "unknown refresh token"));
            if (old.getType() != ObToken.Type.REFRESH || old.getRevokedAt() != null || old.getExpiresAt().isBefore(LocalDateTime.now())
                    || !old.getClientId().equals(client.getClientId())) throw bad("invalid_grant", "the refresh token is not valid");
            if (!old.getJkt().equals(jkt)) throw bad("invalid_dpop_proof", "the refresh token is bound to another key");
            old.setRevokedAt(LocalDateTime.now()); // rotation
            tokenRepository.save(old);
            consent = consentRepository.findById(old.getConsentId()).orElseThrow();
        } else throw bad("unsupported_grant_type", "authorization_code, refresh_token or client_credentials");
        if (!consent.live()) throw bad("invalid_grant", "the consent is " + consent.getStatus());
        String access = Jose.random(32), refresh = Jose.random(32);
        save(ObToken.Type.ACCESS, access, consent, client, jkt, LocalDateTime.now().plusSeconds(ACCESS_SECONDS));
        save(ObToken.Type.REFRESH, refresh, consent, client, jkt, consent.getExpiresAt());
        client.setLastTokenAt(LocalDateTime.now());
        clientRepository.save(client);
        return new TokenResponse(access, "DPoP", ACCESS_SECONDS, refresh, consent.getScopes(), consent.getConsentNo());
    }

    /** A partner acting for itself (BP-69 merchant checkouts): only client scopes, DPoP-bound, no refresh token. */
    private TokenResponse clientToken(ApiClient client, String scope, String jkt) {
        List<String> scopes = scopes(scope);
        Set<String> allowed = new HashSet<>(Arrays.asList(client.getScopes().split(" ")));
        if (scopes.isEmpty() || !CLIENT_SCOPES.containsAll(scopes) || !allowed.containsAll(scopes)) throw bad("invalid_scope", "client scopes allowed: " + client.getScopes());
        String access = Jose.random(32);
        ObToken t = new ObToken();
        t.setTokenHash(SecureTokens.hash(access));
        t.setType(ObToken.Type.ACCESS);
        t.setClientId(client.getClientId());
        t.setScopes(String.join(" ", scopes));
        t.setJkt(jkt);
        t.setExpiresAt(LocalDateTime.now().plusSeconds(ACCESS_SECONDS));
        tokenRepository.save(t);
        client.setLastTokenAt(LocalDateTime.now());
        clientRepository.save(client);
        return new TokenResponse(access, "DPoP", ACCESS_SECONDS, null, t.getScopes(), null);
    }

    /** Checks a client-credentials token, its DPoP proof and scope; returns the partner's client. */
    @Transactional
    public ApiClient clientAccess(String authorization, String dpop, String method, String path, String scope) {
        if (authorization == null || !authorization.startsWith("DPoP ")) throw unauthorized("invalid_token", "Authorization: DPoP <token>");
        String token = authorization.substring(5).trim();
        ObToken t = tokenRepository.findByTokenHash(SecureTokens.hash(token)).orElseThrow(() -> unauthorized("invalid_token", "unknown token"));
        if (t.getType() != ObToken.Type.ACCESS || t.getRevokedAt() != null || t.getExpiresAt().isBefore(LocalDateTime.now()) || t.getConsentId() != null) {
            throw unauthorized("invalid_token", "the token is expired, revoked or not a client token");
        }
        String jkt = proof(dpop, method, path.startsWith("http") ? path : issuer + path, token);
        if (!jkt.equals(t.getJkt())) throw unauthorized("invalid_token", "the token is bound to another key");
        if (t.getScopes() == null || !Arrays.asList(t.getScopes().split(" ")).contains(scope)) throw new AfriException("insufficient_scope: " + scope, ResponseEnum.FORBIDDEN);
        ApiClient client = clientRepository.findByClientId(t.getClientId()).orElseThrow();
        if (client.getStatus() != ApiClient.Status.ACTIVE) throw unauthorized("invalid_client", "the client is " + client.getStatus());
        return client;
    }

    /** Whether the client may act at this institution (a sandbox client only at sandbox institutions, and the reverse). */
    public void requireEnvironment(ApiClient client, String institution) {
        boolean sandbox = institution != null && sandboxInstitutions.contains(institution.toLowerCase(Locale.ROOT));
        if (client.getEnvironment() == ApiClient.Environment.SANDBOX && !sandbox) throw bad("unauthorized_client", "a sandbox client reaches sandbox institutions only");
        if (client.getEnvironment() == ApiClient.Environment.PRODUCTION && sandbox) throw bad("unauthorized_client", "a production client does not reach the sandbox");
    }

    private void save(ObToken.Type type, String value, ObConsent consent, ApiClient client, String jkt, LocalDateTime expires) {
        ObToken t = new ObToken();
        t.setTokenHash(SecureTokens.hash(value));
        t.setType(type);
        t.setConsentId(consent.getId());
        t.setClientId(client.getClientId());
        t.setJkt(jkt);
        t.setExpiresAt(expires);
        tokenRepository.save(t);
    }

    /** Checks a DPoP proof (RFC 9449) and returns the thumbprint of its key. */
    @SuppressWarnings("unchecked")
    String proof(String dpop, String method, String url, String accessToken) {
        Jose.Jws p;
        try {
            p = Jose.parse(dpop);
        } catch (IllegalArgumentException e) {
            throw unauthorized("invalid_dpop_proof", "a DPoP proof is required");
        }
        if (!"dpop+jwt".equals(p.header().get("typ")) || !(p.header().get("jwk") instanceof Map<?, ?> jwkRaw)) throw unauthorized("invalid_dpop_proof", "typ dpop+jwt with a jwk header");
        Map<String, Object> jwk = (Map<String, Object>) jwkRaw;
        if (jwk.containsKey("d")) throw unauthorized("invalid_dpop_proof", "the proof carries a private key");
        if (!Jose.verify(p, jwk)) throw unauthorized("invalid_dpop_proof", "bad signature");
        if (!method.equals(p.claim("htm")) || p.claim("htu") == null || !stripQuery(p.claim("htu")).equals(stripQuery(url))) throw unauthorized("invalid_dpop_proof", "htm/htu do not match the request");
        long now = System.currentTimeMillis() / 1000, iat = p.longClaim("iat");
        if (Math.abs(now - iat) > SKEW_SECONDS) throw unauthorized("invalid_dpop_proof", "the proof is stale");
        if (accessToken != null && !Jose.sha256b64(accessToken).equals(p.claim("ath"))) throw unauthorized("invalid_dpop_proof", "ath does not match the token");
        String jkt = Jose.thumbprint(jwk);
        once("dpop:" + jkt + ":" + p.claim("jti"), iat + SKEW_SECONDS);
        return jkt;
    }

    // ---------------------------------------------------------------- resource calls (step 4)

    /** Checks the DPoP-bound token, the proof, the consent and the scope of one API call. */
    @Transactional
    public Access access(String authorization, String dpop, String method, String path, String scope) {
        if (authorization == null || !authorization.startsWith("DPoP ")) throw unauthorized("invalid_token", "Authorization: DPoP <token>");
        String token = authorization.substring(5).trim();
        ObToken t = tokenRepository.findByTokenHash(SecureTokens.hash(token)).orElseThrow(() -> unauthorized("invalid_token", "unknown token"));
        if (t.getType() != ObToken.Type.ACCESS || t.getRevokedAt() != null || t.getExpiresAt().isBefore(LocalDateTime.now())) throw unauthorized("invalid_token", "the token is expired or revoked");
        String jkt = proof(dpop, method, issuer + path, token);
        if (!jkt.equals(t.getJkt())) throw unauthorized("invalid_token", "the token is bound to another key");
        if (t.getConsentId() == null) throw unauthorized("invalid_token", "a client token does not act for a customer");
        ObConsent consent = consentRepository.findById(t.getConsentId()).orElseThrow();
        if (!consent.live()) throw unauthorized("invalid_token", "the consent is " + consent.getStatus());
        if (!Arrays.asList(consent.getScopes().split(" ")).contains(scope)) throw new AfriException("insufficient_scope: " + scope + " is not in the consent", ResponseEnum.FORBIDDEN);
        consent.setLastUsedAt(LocalDateTime.now());
        consentRepository.save(consent);
        return new Access(consent, clientRepository.findByClientId(t.getClientId()).orElseThrow());
    }

    /** Who a presented token belongs to, even when the call is refused (for the access log and usage). */
    @Transactional(readOnly = true)
    public Optional<ObToken> tokenOf(String authorization) {
        if (authorization == null || !authorization.startsWith("DPoP ")) return Optional.empty();
        return tokenRepository.findByTokenHash(SecureTokens.hash(authorization.substring(5).trim()));
    }

    // ---------------------------------------------------------------- revocation (step 5)

    @Transactional
    public ObConsent revoke(ObConsent consent, String by) {
        if (consent.getStatus() != ObConsent.Status.ACTIVE) return consent;
        consent.setStatus(ObConsent.Status.REVOKED);
        consent.setRevokedAt(LocalDateTime.now());
        consent.setRevokedBy(by);
        consentRepository.save(consent);
        for (ObToken t : tokenRepository.findByConsentIdAndRevokedAtIsNull(consent.getId())) {
            t.setRevokedAt(LocalDateTime.now());
            tokenRepository.save(t);
        }
        clientRepository.findByClientId(consent.getClientId()).ifPresent(c -> webhooks.send(c, "consent.revoked", Map.of("consentId", consent.getConsentNo(),
                "scopes", consent.getScopes(), "revokedBy", by, "revokedAt", consent.getRevokedAt().toString())));
        log.info("OB_CONSENT_REVOKED {} of {} by {}", consent.getConsentNo(), consent.getClientId(), by);
        return consent;
    }

    // ---------------------------------------------------------------- helpers

    private void once(String key, long expEpoch) {
        String k = key.length() > 200 ? key.substring(0, 200) : key;
        if (key.endsWith(":null")) throw unauthorized("invalid_request", "a jti is required");
        if (jtiRepository.existsByJtiKey(k)) throw unauthorized("invalid_request", "replayed jti");
        UsedJti j = new UsedJti();
        j.setJtiKey(k);
        j.setExpiresAt(LocalDateTime.now().plus(Math.max(60, expEpoch - System.currentTimeMillis() / 1000), ChronoUnit.SECONDS));
        jtiRepository.save(j);
    }

    static List<String> scopes(String s) {
        return s == null ? List.of() : Arrays.stream(s.trim().split("\\s+")).filter(x -> !x.isBlank()).distinct().toList();
    }

    private static String stripQuery(String u) {
        int q = u.indexOf('?');
        return q < 0 ? u : u.substring(0, q);
    }

    private static String param(String name, String value) {
        return value == null ? "" : "&" + name + "=" + URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    static AfriException unauthorized(String error, String description) {
        return new AfriException(error + ": " + description, ResponseEnum.AUTH_ERROR);
    }

    static AfriException bad(String error, String description) {
        return new AfriException(error + ": " + description, ResponseEnum.VALIDATION_ERROR);
    }
}
