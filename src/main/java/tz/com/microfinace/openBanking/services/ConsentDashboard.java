package tz.com.microfinace.openBanking.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.openBanking.entities.ObAccessLog;
import tz.com.microfinace.openBanking.entities.ObConsent;
import tz.com.microfinace.openBanking.repositories.ApiClientRepository;
import tz.com.microfinace.openBanking.repositories.ObAccessLogRepository;
import tz.com.microfinace.openBanking.repositories.ObConsentRepository;
import tz.com.microfinace.selfService.entities.CustomerCredential;
import tz.com.microfinace.selfService.services.CustomerAuthService;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** The customer's view of third-party access (FR-CHN-05, BP-60 step 5): who sees what, until when, last used; revoke at once. */
@Service
@RequiredArgsConstructor
public class ConsentDashboard {
    private final CustomerAuthService customerAuth;
    private final ObConsentRepository consentRepository;
    private final ApiClientRepository clientRepository;
    private final ObAccessLogRepository logRepository;
    private final AuthorizationServer as;

    public record Grant(UUID consentId, String consentNo, String thirdParty, List<String> scopes, int resources, String status, LocalDateTime grantedAt,
                        LocalDateTime expiresAt, LocalDateTime lastUsedAt, List<String> recentCalls) {
    }

    @Transactional(readOnly = true)
    public List<Grant> grants(AuthContext ctx) {
        CustomerCredential c = customerAuth.credentialOf(ctx.userId());
        return consentRepository.findByTenantIdAndCustomerIdOrderByCreatedAtDesc(c.getTenantId(), c.getCustomerId()).stream().map(this::grant).toList();
    }

    @Transactional
    public Grant revoke(UUID consentId, AuthContext ctx) {
        CustomerCredential c = customerAuth.credentialOf(ctx.userId());
        ObConsent consent = consentRepository.findByIdAndTenantId(consentId, c.getTenantId()).filter(x -> x.getCustomerId().equals(c.getCustomerId()))
                .orElseThrow(() -> new AfriException("Not found", ResponseEnum.NOT_FOUND));
        return grant(as.revoke(consent, "CUSTOMER"));
    }

    private Grant grant(ObConsent x) {
        String name = clientRepository.findByClientId(x.getClientId()).map(cl -> cl.getName()).orElse(x.getClientId());
        String status = x.getStatus() == ObConsent.Status.ACTIVE && !x.live() ? "EXPIRED" : x.getStatus().name();
        List<String> calls = logRepository.findTop50ByConsentIdOrderByCreatedAtDesc(x.getId()).stream().limit(5)
                .map((ObAccessLog l) -> l.getCreatedAt() + " " + l.getMethod() + " " + l.getPath() + " " + l.getStatus()).toList();
        return new Grant(x.getId(), x.getConsentNo(), name, AuthorizationServer.scopes(x.getScopes()), x.getResourceIds().split(" ").length, status, x.getCreatedAt(),
                x.getExpiresAt(), x.getLastUsedAt(), calls);
    }
}
