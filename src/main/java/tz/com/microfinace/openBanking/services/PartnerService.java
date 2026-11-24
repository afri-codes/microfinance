package tz.com.microfinace.openBanking.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.openBanking.entities.ApiClient;
import tz.com.microfinace.openBanking.entities.ApiDeprecation;
import tz.com.microfinace.openBanking.entities.ApiPartner;
import tz.com.microfinace.openBanking.repositories.ApiClientRepository;
import tz.com.microfinace.openBanking.repositories.ApiDeprecationRepository;
import tz.com.microfinace.openBanking.repositories.ApiPartnerRepository;
import tz.com.microfinace.openBanking.repositories.ObAccessLogRepository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Partner and developer onboarding (BP-60, replacing the first part of BP-46): application; due diligence and
 * contract, then a sandbox client; conformance (keys, redirect URIs, signed webhook answered, a full sandbox token
 * exchange); production registration approved by a second platform user; usage monitoring; versions with at least
 * twelve months' deprecation notice.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PartnerService {
    private final ApiPartnerRepository partnerRepository;
    private final ApiClientRepository clientRepository;
    private final ApiDeprecationRepository deprecationRepository;
    private final ObAccessLogRepository logRepository;
    private final Webhooks webhooks;

    public record Application(String name, String contactEmail, String website, String country, String purpose) {
    }

    public record ClientRequest(String name, ApiClient.Environment environment, String jwks, List<String> redirectUris, List<String> scopes, String webhookUrl) {
    }

    /** The registration answer: the webhook secret is shown here once and never again. */
    public record Registered(ApiClient client, String webhookSecret) {
    }

    public record Conformance(String clientId, boolean passed, List<String> checks) {
    }

    public record Usage(String clientId, long calls24h, long refused24h, long calls30d) {
    }

    public record DeprecationRequest(String api, String version, LocalDate sunsetOn, String replacement, String note) {
    }

    @Transactional
    public ApiPartner apply(Application a) {
        if (a == null || a.name() == null || a.name().isBlank() || a.contactEmail() == null || !a.contactEmail().contains("@")) {
            throw new AfriException("Give the company name and a contact email", ResponseEnum.VALIDATION_ERROR);
        }
        ApiPartner p = new ApiPartner();
        p.setName(a.name().trim());
        p.setContactEmail(a.contactEmail().trim().toLowerCase(Locale.ROOT));
        p.setWebsite(a.website());
        p.setCountry(a.country());
        p.setPurpose(a.purpose());
        return partnerRepository.save(p);
    }

    @Transactional(readOnly = true)
    public List<ApiPartner> partners() {
        return partnerRepository.findAllByOrderByCreatedAtDesc();
    }

    /** Due diligence done and the contract signed: the partner may use the sandbox. */
    @Transactional
    public ApiPartner admitToSandbox(UUID id, String dueDiligence, String contractRef, AuthContext ctx) {
        ApiPartner p = partner(id);
        if (p.getStatus() != ApiPartner.Status.APPLIED) throw new AfriException("The partner is " + p.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (dueDiligence == null || dueDiligence.isBlank() || contractRef == null || contractRef.isBlank()) {
            throw new AfriException("Record the due diligence and the signed contract", ResponseEnum.VALIDATION_ERROR);
        }
        p.setDueDiligence(dueDiligence.trim());
        p.setContractRef(contractRef.trim());
        p.setStatus(ApiPartner.Status.SANDBOX);
        p.setApprovedBy(ctx.userId());
        p.setApprovedAt(LocalDateTime.now());
        return partnerRepository.save(p);
    }

    /** Production, once a sandbox client passed conformance; by a platform user other than who admitted the partner. */
    @Transactional
    public ApiPartner promote(UUID id, AuthContext ctx) {
        ApiPartner p = partner(id);
        if (p.getStatus() != ApiPartner.Status.SANDBOX) throw new AfriException("The partner is " + p.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(p.getApprovedBy(), ctx.userId());
        boolean conformant = clientRepository.findByPartnerIdOrderByCreatedAt(id).stream()
                .anyMatch(c -> c.getEnvironment() == ApiClient.Environment.SANDBOX && c.getConformancePassedAt() != null);
        if (!conformant) throw new AfriException("No sandbox client of the partner has passed conformance", ResponseEnum.VALIDATION_ERROR);
        p.setStatus(ApiPartner.Status.PRODUCTION);
        p.setProductionBy(ctx.userId());
        return partnerRepository.save(p);
    }

    @Transactional
    public ApiPartner suspend(UUID id, String reason, AuthContext ctx) {
        ApiPartner p = partner(id);
        if (reason == null || reason.isBlank()) throw new AfriException("Say why", ResponseEnum.VALIDATION_ERROR);
        p.setStatus(ApiPartner.Status.SUSPENDED);
        p.setStatusReason(reason.trim());
        for (ApiClient c : clientRepository.findByPartnerIdOrderByCreatedAt(id)) {
            c.setStatus(ApiClient.Status.SUSPENDED);
            clientRepository.save(c);
        }
        return partnerRepository.save(p);
    }

    @Transactional
    public Registered register(UUID partnerId, ClientRequest r, AuthContext ctx) {
        ApiPartner p = partner(partnerId);
        if (r == null || r.environment() == null || r.jwks() == null || r.scopes() == null || r.scopes().isEmpty()) {
            throw new AfriException("Give the environment, JWKS, redirect URIs and scopes", ResponseEnum.VALIDATION_ERROR);
        }
        // redirect URIs serve the customer's consent; a merchant acting for itself (client scopes only) has none
        boolean consents = r.scopes().stream().anyMatch(AuthorizationServer.SCOPES::contains);
        if (consents && (r.redirectUris() == null || r.redirectUris().isEmpty())) {
            throw new AfriException("Give the redirect URIs for the customer's consent", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.environment() == ApiClient.Environment.SANDBOX && p.getStatus() != ApiPartner.Status.SANDBOX && p.getStatus() != ApiPartner.Status.PRODUCTION) {
            throw new AfriException("The partner is not admitted to the sandbox", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.environment() == ApiClient.Environment.PRODUCTION && p.getStatus() != ApiPartner.Status.PRODUCTION) {
            throw new AfriException("Production clients are registered once the partner passed conformance and was promoted", ResponseEnum.VALIDATION_ERROR);
        }
        Set<String> known = new TreeSet<>(AuthorizationServer.SCOPES);
        known.addAll(AuthorizationServer.CLIENT_SCOPES);
        if (!known.containsAll(r.scopes())) throw new AfriException("Scopes are " + known, ResponseEnum.VALIDATION_ERROR);
        try {
            for (Map<String, Object> k : Jose.keys(r.jwks())) {
                if (k.containsKey("d")) throw new AfriException("The JWKS holds a private key; send public keys only", ResponseEnum.VALIDATION_ERROR);
                Jose.publicKey(k);
            }
        } catch (AfriException e) {
            throw e;
        } catch (Exception e) {
            throw new AfriException("The JWKS must hold EC P-256 public keys: " + e.getMessage(), ResponseEnum.VALIDATION_ERROR);
        }
        ApiClient c = new ApiClient();
        c.setPartnerId(partnerId);
        c.setClientId((r.environment() == ApiClient.Environment.SANDBOX ? "sbx-" : "prd-") + Jose.random(12).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "x"));
        c.setName(r.name() == null ? p.getName() : r.name().trim());
        c.setEnvironment(r.environment());
        c.setJwks(r.jwks());
        c.setRedirectUris(r.redirectUris() == null ? "" : String.join(" ", r.redirectUris()));
        c.setScopes(String.join(" ", r.scopes()));
        c.setWebhookUrl(r.webhookUrl());
        c.setCreatedBy(ctx.userId());
        c = clientRepository.save(c);
        return new Registered(c, webhooks.secretFor(c.getClientId()));
    }

    /** The conformance suite (BP-60): keys, redirect URIs, a signed test webhook answered, and a full sandbox token exchange. */
    @Transactional
    public Conformance conformance(String clientId, AuthContext ctx) {
        ApiClient c = clientRepository.findByClientId(clientId).orElseThrow(() -> new AfriException("Client not found", ResponseEnum.NOT_FOUND));
        List<String> checks = new ArrayList<>();
        boolean ok = true;
        try {
            Jose.keys(c.getJwks()).forEach(k -> {
                try {
                    Jose.publicKey(k);
                } catch (Exception e) {
                    throw new IllegalArgumentException(e.getMessage());
                }
            });
            checks.add("PASS keys: EC P-256 public keys for private_key_jwt and ES256");
        } catch (RuntimeException e) {
            ok = false;
            checks.add("FAIL keys: " + e.getMessage());
        }
        boolean uris = Arrays.stream(c.getRedirectUris().split(" ")).filter(u -> !u.isBlank()).allMatch(u -> u.startsWith("https://")
                || c.getEnvironment() == ApiClient.Environment.SANDBOX && (u.startsWith("http://localhost") || u.startsWith("http://127.0.0.1")));
        checks.add((uris ? "PASS" : "FAIL") + " redirect URIs are HTTPS (localhost allowed in the sandbox)");
        ok &= uris;
        boolean hook = webhooks.send(c, "conformance.test", Map.of("clientId", c.getClientId()));
        checks.add((hook ? "PASS" : "FAIL") + " signed webhook answered 2xx within 10 seconds");
        ok &= hook;
        boolean flow = c.getLastTokenAt() != null;
        checks.add((flow ? "PASS" : "FAIL") + " a PAR, consent and DPoP-bound token exchange completed" + (flow ? " (" + c.getLastTokenAt() + ")" : ""));
        ok &= flow;
        c.setConformanceReport(String.join("; ", checks));
        if (ok) c.setConformancePassedAt(LocalDateTime.now());
        clientRepository.save(c);
        return new Conformance(clientId, ok, checks);
    }

    @Transactional(readOnly = true)
    public List<ApiClient> clients(UUID partnerId) {
        return clientRepository.findByPartnerIdOrderByCreatedAt(partnerId);
    }

    @Transactional(readOnly = true)
    public Usage usage(String clientId) {
        LocalDateTime now = LocalDateTime.now();
        return new Usage(clientId, logRepository.countByClientIdAndCreatedAtAfter(clientId, now.minusDays(1)),
                logRepository.countByClientIdAndStatusGreaterThanEqualAndCreatedAtAfter(clientId, 400, now.minusDays(1)), logRepository.countByClientIdAndCreatedAtAfter(clientId, now.minusDays(30)));
    }

    @Transactional
    public ApiDeprecation deprecate(DeprecationRequest r, AuthContext ctx) {
        if (r == null || r.api() == null || r.version() == null || r.sunsetOn() == null) throw new AfriException("Give the API, version and sunset date", ResponseEnum.VALIDATION_ERROR);
        if (r.sunsetOn().isBefore(LocalDate.now().plusMonths(12))) throw new AfriException("A version is retired with at least twelve months' notice", ResponseEnum.VALIDATION_ERROR);
        ApiDeprecation d = new ApiDeprecation();
        d.setApi(r.api());
        d.setVersion(r.version());
        d.setAnnouncedOn(LocalDate.now());
        d.setSunsetOn(r.sunsetOn());
        d.setReplacement(r.replacement());
        d.setNote(r.note());
        d.setCreatedBy(ctx.userId());
        return deprecationRepository.save(d);
    }

    @Transactional(readOnly = true)
    public List<ApiDeprecation> deprecations() {
        return deprecationRepository.findAllByOrderBySunsetOn();
    }

    private ApiPartner partner(UUID id) {
        return partnerRepository.findById(id).orElseThrow(() -> new AfriException("Partner not found", ResponseEnum.NOT_FOUND));
    }
}
