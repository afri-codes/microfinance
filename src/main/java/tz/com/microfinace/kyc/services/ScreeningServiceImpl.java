package tz.com.microfinace.kyc.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.kyc.dto.ScreeningResolutionRequest;
import tz.com.microfinace.kyc.dto.ScreeningResultResponse;
import tz.com.microfinace.kyc.dto.WatchlistEntryRequest;
import tz.com.microfinace.kyc.dto.WatchlistEntryResponse;
import tz.com.microfinace.kyc.entities.*;
import tz.com.microfinace.kyc.repositories.KycProfileRepository;
import tz.com.microfinace.kyc.repositories.ScreeningResultRepository;
import tz.com.microfinace.kyc.repositories.WatchlistEntryRepository;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.entities.TenantStatus;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class ScreeningServiceImpl implements ScreeningService {
    private final WatchlistEntryRepository watchlistRepository;
    private final ScreeningResultRepository resultRepository;
    private final KycProfileRepository profileRepository;
    private final CustomerService customerService;
    private final TenantService tenantService;
    private final ApplicationEventPublisher eventPublisher;

    /** Name similarity from which a hit is raised for review (0-1). */
    @Value("${kyc.screening.name-threshold:0.88}")
    private double nameThreshold;

    @Override
    @Transactional
    public List<ScreeningResult> screen(CustomerKycView customer) {
        String name = customer.displayName();
        String idNumber = normalizeId(customer.idNumber());
        int raised = 0;
        for (WatchlistEntry entry : watchlistRepository.findApplicable(customer.tenantId())) {
            BigDecimal score = score(entry, name, idNumber, customer);
            if (score == null || resultRepository.existsByCustomerIdAndWatchlistEntryId(customer.id(), entry.getId())) {
                continue;
            }
            ScreeningResult hit = new ScreeningResult(customer.tenantId(), customer.id(), entry.getId(), entry.getListName(),
                    entry.getListVersion(), entry.getCategory(), entry.getFullName(), score, ScreeningStatus.POTENTIAL, null, null, null);
            resultRepository.save(hit);
            raised++;
        }
        if (raised > 0) {
            log.warn("Screening raised {} potential match(es) for customer {}", raised, customer.customerNo());
        }
        return resultRepository.findByCustomerId(customer.id());
    }

    /** 1.0 for the same ID number; name similarity when names are close and dates of birth do not contradict; else null. */
    private BigDecimal score(WatchlistEntry entry, String name, String idNumber, CustomerKycView customer) {
        if (idNumber != null && idNumber.equals(normalizeId(entry.getIdNumber()))) {
            return BigDecimal.ONE.setScale(4, RoundingMode.HALF_UP);
        }
        boolean dobConflict = entry.getDateOfBirth() != null && customer.dateOfBirth() != null
                && !entry.getDateOfBirth().equals(customer.dateOfBirth());
        double similarity = NameMatcher.similarity(name, entry.getFullName());
        return similarity >= nameThreshold && !dobConflict ? BigDecimal.valueOf(similarity).setScale(4, RoundingMode.HALF_UP) : null;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ScreeningResultResponse> getAlerts(ScreeningStatus status, Pageable pageable, AuthContext ctx) {
        return resultRepository.findByTenantIdAndStatus(requireTenant(ctx), status == null ? ScreeningStatus.POTENTIAL : status, pageable)
                .map(ScreeningResultResponse::from);
    }

    @Override
    @Transactional
    public ScreeningResultResponse resolve(UUID alertId, ScreeningResolutionRequest request, AuthContext ctx) {
        ScreeningResult hit = resultRepository.findByIdAndTenantId(alertId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Screening alert not found", ResponseEnum.NOT_FOUND));
        if (hit.getStatus() != ScreeningStatus.POTENTIAL) {
            throw new AfriException("This alert was already resolved as " + hit.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        if (request.getOutcome() == ScreeningStatus.POTENTIAL) {
            throw new AfriException("Resolve as TRUE_MATCH or FALSE_POSITIVE", ResponseEnum.VALIDATION_ERROR);
        }
        hit.setStatus(request.getOutcome());
        hit.setReviewedBy(ctx.userId());
        hit.setReviewedAt(LocalDateTime.now());
        hit.setReviewNote(request.getNote());
        resultRepository.save(hit);
        if (request.getOutcome() == ScreeningStatus.TRUE_MATCH) {
            applyTrueMatch(hit, ctx);
        }
        log.info("Screening alert {} on customer {} resolved as {} by {}", alertId, hit.getCustomerId(), hit.getStatus(), ctx.userId());
        return ScreeningResultResponse.from(hit);
    }

    private void applyTrueMatch(ScreeningResult hit, AuthContext ctx) {
        KycProfile profile = profileRepository.findByTenantIdAndCustomerId(hit.getTenantId(), hit.getCustomerId()).orElse(null);
        if (hit.getCategory() == ListCategory.PEP) {
            // PEPs are high risk: enhanced due diligence with a second approval (BP-08 step 7)
            if (profile != null) {
                profile.setPep(true);
                profile.setRiskLevel(RiskLevel.HIGH);
                if (profile.getStatus() == KycStatus.APPROVED && profile.getTier() != KycTier.ENHANCED) {
                    profile.setStatus(KycStatus.REVIEW_DUE);
                    customerService.updateKycStatus(hit.getTenantId(), hit.getCustomerId(), KycStatus.REVIEW_DUE.name());
                }
                profileRepository.save(profile);
            }
            return;
        }
        // Sanctions and blacklist: onboarding is blocked; branch staff cannot override (BP-08 controls)
        log.warn("Confirmed {} match for customer {} on {} ({}): KYC rejected, escalate to the MLRO",
                hit.getCategory(), hit.getCustomerId(), hit.getListName(), hit.getListVersion());
        if (profile != null) {
            profile.setStatus(KycStatus.REJECTED);
            profile.setDecisionReason("Confirmed " + hit.getCategory().name().toLowerCase(Locale.ROOT) + " match on " + hit.getListName());
            profileRepository.save(profile);
        }
        customerService.updateKycStatus(hit.getTenantId(), hit.getCustomerId(), KycStatus.REJECTED.name());
    }

    @Override
    @Transactional
    public int rescreenInstitution(UUID tenantId) {
        int screened = 0;
        Page<UUID> page;
        int pageNo = 0;
        do {
            page = customerService.getOpenCustomerIds(tenantId, PageRequest.of(pageNo++, 200));
            for (UUID customerId : page) {
                screen(customerService.getForKyc(tenantId, customerId));
                screened++;
            }
        } while (page.hasNext());
        return screened;
    }

    /**
     * Re-screens after a list change has committed: the institution, or every active institution for a global list. Off
     * the request (a global list rescreens every customer of every institution, which takes minutes).
     */
    @org.springframework.scheduling.annotation.Async
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onWatchlistChanged(WatchlistChangedEvent event) {
        if (event.tenantId() != null) {
            log.info("List {} changed: re-screened {} customer(s)", event.listName(), rescreenInstitution(event.tenantId()));
            return;
        }
        int total = 0;
        Page<TenantResponse> tenants;
        int pageNo = 0;
        do {
            tenants = tenantService.getTenants(TenantStatus.ACTIVE, PageRequest.of(pageNo++, 100));
            for (TenantResponse tenant : tenants) {
                total += rescreenInstitution(tenant.getId());
            }
        } while (tenants.hasNext());
        log.info("Global list {} changed: re-screened {} customer(s)", event.listName(), total);
    }

    @Override
    @Transactional
    public WatchlistEntryResponse addEntry(WatchlistEntryRequest r, AuthContext ctx) {
        // Platform staff maintain the global sanctions and PEP lists; an institution only its own lists
        if (!ctx.isPlatform() && r.getCategory() == ListCategory.SANCTION) {
            throw new AfriException("Sanctions lists are maintained by the platform", ResponseEnum.FORBIDDEN);
        }
        if (watchlistRepository.alreadyListed(ctx.tenantId(), r.getListName(), r.getFullName().trim(), normalizeId(r.getIdNumber()), r.getDateOfBirth())) {
            throw new AfriException(r.getFullName().trim() + " is already on " + r.getListName(), ResponseEnum.VALIDATION_ERROR);
        }
        WatchlistEntry entry = new WatchlistEntry(ctx.tenantId(), r.getListName(), r.getListVersion(), r.getCategory(),
                r.getFullName().trim(), normalizeId(r.getIdNumber()), r.getDateOfBirth(), r.getCountryCode(), r.getRemarks());
        entry.setCreatedBy(ctx.userId());
        entry = watchlistRepository.save(entry);
        eventPublisher.publishEvent(new WatchlistChangedEvent(ctx.tenantId(), entry.getListName()));
        return WatchlistEntryResponse.from(entry);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<WatchlistEntryResponse> getEntries(String listName, Pageable pageable, AuthContext ctx) {
        return watchlistRepository.findOwn(ctx.tenantId(), listName, pageable).map(WatchlistEntryResponse::from);
    }

    @Override
    @Transactional
    public void deleteEntry(UUID entryId, AuthContext ctx) {
        WatchlistEntry entry = watchlistRepository.findOwn(entryId, ctx.tenantId())
                .orElseThrow(() -> new AfriException("List entry not found", ResponseEnum.NOT_FOUND));
        watchlistRepository.delete(entry);
        log.info("List entry {} ({}) removed by {}", entryId, entry.getListName(), ctx.userId());
    }

    static String normalizeId(String id) {
        if (id == null) return null;
        String normalized = id.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        return normalized.isEmpty() ? null : normalized;
    }

    private static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) {
            throw new AfriException("Screening alerts belong to an institution", ResponseEnum.FORBIDDEN);
        }
        return Objects.requireNonNull(ctx.tenantId());
    }
}
