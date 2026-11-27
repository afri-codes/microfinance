package tz.com.microfinace.tenant.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.tenant.entities.TenantBranding;
import tz.com.microfinace.tenant.repositories.TenantBrandingRepository;

import javax.naming.NamingEnumeration;
import javax.naming.directory.Attribute;
import javax.naming.directory.InitialDirContext;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Custom domains (BP-01 step 7). An institution names its domain in its branding and receives a verification token; it
 * publishes a DNS TXT record {@code _microfinance-verify.<domain>} with that token; this service looks it up and marks the
 * domain verified. Only verified domains are listed for the ingress, which then requests their TLS certificate.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CustomDomains {
    static final String PREFIX = "_microfinance-verify.";

    private final TenantBrandingRepository brandingRepository;

    public record DomainStatus(String domain, String txtRecordName, String txtRecordValue, LocalDateTime verifiedAt) {
    }

    @Transactional(readOnly = true)
    public DomainStatus status(UUID tenantId) {
        return view(branding(tenantId));
    }

    @Transactional
    public DomainStatus verify(UUID tenantId) {
        TenantBranding b = branding(tenantId);
        if (b.getCustomDomain() == null) throw new AfriException("No custom domain is set in the branding", ResponseEnum.VALIDATION_ERROR);
        if (b.getDomainVerifiedAt() != null) return view(b);
        List<String> found = txt(PREFIX + b.getCustomDomain());
        if (!found.contains(b.getDomainVerificationToken())) {
            throw new AfriException("The TXT record " + PREFIX + b.getCustomDomain() + " does not hold the token yet (found " + found.size()
                    + " value(s)); DNS changes can take an hour", ResponseEnum.VALIDATION_ERROR);
        }
        b.setDomainVerifiedAt(LocalDateTime.now());
        brandingRepository.save(b);
        log.info("CUSTOM_DOMAIN_VERIFIED {} for tenant {}", b.getCustomDomain(), tenantId);
        return view(b);
    }

    /** Verified domains, for the ingress / certificate automation. */
    @Transactional(readOnly = true)
    public List<String> verifiedDomains() {
        return brandingRepository.findAll().stream().filter(b -> b.getCustomDomain() != null && b.getDomainVerifiedAt() != null)
                .map(TenantBranding::getCustomDomain).sorted().toList();
    }

    List<String> txt(String name) {
        List<String> out = new ArrayList<>();
        Hashtable<String, String> env = new Hashtable<>();
        env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
        try {
            Attribute a = new InitialDirContext(env).getAttributes(name, new String[]{"TXT"}).get("TXT");
            if (a == null) return out;
            NamingEnumeration<?> values = a.getAll();
            while (values.hasMore()) out.add(String.valueOf(values.next()).replace("\"", "").trim());
        } catch (Exception e) {
            log.info("TXT lookup of {} found nothing: {}", name, e.getMessage());
        }
        return out;
    }

    private TenantBranding branding(UUID tenantId) {
        return brandingRepository.findByTenantId(tenantId)
                .orElseThrow(() -> new AfriException("Institution not found", ResponseEnum.NOT_FOUND));
    }

    private static DomainStatus view(TenantBranding b) {
        return new DomainStatus(b.getCustomDomain(), b.getCustomDomain() == null ? null : PREFIX + b.getCustomDomain(), b.getDomainVerificationToken(),
                b.getDomainVerifiedAt());
    }
}
