package tz.com.microfinace.tenant.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.tenant.dto.*;
import tz.com.microfinace.tenant.entities.*;
import tz.com.microfinace.tenant.repositories.*;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class TenantServiceImpl implements TenantService {
    private static final Set<String> COUNTRY_CODES = Set.of(Locale.getISOCountries());

    private final TenantRepository tenantRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.privacy.services.Residency residency;
    private final SubscriptionPlanRepository planRepository;
    private final TenantSettingsRepository settingsRepository;
    private final TenantBrandingRepository brandingRepository;
    private final TenantFeatureRepository featureRepository;
    private final TenantStatusRequestRepository statusRequestRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock = Clock.systemUTC();

    @Override
    @Transactional
    public TenantResponse createTenant(CreateTenantRequest request, UUID userId) {
        requireUser(userId);
        String code = request.getCode().toLowerCase(Locale.ROOT);
        if (tenantRepository.existsByCodeIgnoreCase(code)) {
            throw new AfriException("A tenant with code '" + code + "' already exists", ResponseEnum.VALIDATION_ERROR);
        }
        if (!COUNTRY_CODES.contains(request.getCountryCode())) {
            throw new AfriException("Unknown country code " + request.getCountryCode(), ResponseEnum.VALIDATION_ERROR);
        }
        SubscriptionPlan plan = planRepository.findByCode(request.getPlanCode())
                .orElseThrow(() -> new AfriException("Unknown subscription plan " + request.getPlanCode(), ResponseEnum.VALIDATION_ERROR));
        validateSettings(request.getSettings());

        Tenant tenant = new Tenant();
        tenant.setCode(code);
        tenant.setLegalName(request.getLegalName());
        tenant.setInstitutionType(request.getInstitutionType());
        tenant.setLicenceNo(request.getLicenceNo());
        tenant.setRegulator(request.getRegulator());
        tenant.setCountryCode(request.getCountryCode());
        if (residency != null) residency.requireAllowed(request.getCountryCode(), request.getHomeRegion()); // BR-27 (BP-47 step 1)
        tenant.setHomeRegion(request.getHomeRegion() == null ? null : request.getHomeRegion().trim().toUpperCase(Locale.ROOT));
        tenant.setPlan(plan);
        tenant.setContactName(request.getContactName());
        tenant.setContactEmail(request.getContactEmail());
        tenant.setContactPhone(request.getContactPhone());
        tenant.setStatus(TenantStatus.PENDING);
        tenant.setAdministrators(administrators(request));
        tenant.setCreatedBy(userId); // the maker; no JPA auditor is configured, so it is set here
        tenant = tenantRepository.save(tenant);

        TenantSettings settings = new TenantSettings();
        settings.setTenant(tenant);
        settings.setCreatedBy(userId);
        applySettings(settings, request.getSettings());
        settingsRepository.save(settings);

        TenantBranding branding = new TenantBranding();
        branding.setTenant(tenant);
        branding.setCreatedBy(userId);
        if (request.getBranding() != null) {
            applyBranding(branding, request.getBranding(), tenant.getId());
        }
        brandingRepository.save(branding);

        log.info("Tenant {} created by {} (pending activation)", tenant.getCode(), userId);
        publish(TenantLifecycleEvent.Type.CREATED, tenant, userId);
        return TenantResponse.from(tenant);
    }

    @Override
    @Transactional
    public TenantResponse updateTenant(UUID tenantId, UpdateTenantRequest request) {
        Tenant tenant = findTenant(tenantId);
        if (tenant.getStatus() == TenantStatus.TERMINATED) {
            throw new AfriException("A terminated tenant cannot be changed", ResponseEnum.VALIDATION_ERROR);
        }
        tenant.setLegalName(request.getLegalName());
        tenant.setLicenceNo(request.getLicenceNo());
        tenant.setRegulator(request.getRegulator());
        tenant.setContactName(request.getContactName());
        tenant.setContactEmail(request.getContactEmail());
        tenant.setContactPhone(request.getContactPhone());
        return TenantResponse.from(tenantRepository.save(tenant));
    }

    @Override
    @Transactional(readOnly = true)
    public TenantResponse getTenant(UUID tenantId) {
        return TenantResponse.from(findTenant(tenantId));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<TenantResponse> getTenants(TenantStatus status, Pageable pageable) {
        Page<Tenant> page = status == null ? tenantRepository.findAll(pageable) : tenantRepository.findByStatus(status, pageable);
        return page.map(TenantResponse::from);
    }

    @Override
    @Transactional
    public TenantResponse activateTenant(UUID tenantId, UUID userId) {
        Tenant tenant = findTenant(tenantId);
        tenant.activate(userId, LocalDateTime.now(clock));
        tenant.setUpdatedBy(userId);
        tenant = tenantRepository.save(tenant);
        log.info("Tenant {} activated by {}", tenant.getCode(), userId);
        publish(TenantLifecycleEvent.Type.ACTIVATED, tenant, userId);
        return TenantResponse.from(tenant);
    }

    @Override
    @Transactional
    public TenantStatusRequestResponse requestStatusChange(UUID tenantId, StatusAction action, String reason, UUID userId) {
        requireUser(userId);
        Tenant tenant = findTenant(tenantId);
        tenant.requireCanApply(action);
        if (statusRequestRepository.existsByTenantIdAndStatus(tenantId, RequestStatus.PENDING_APPROVAL)) {
            throw new AfriException("A status change for this tenant is already waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        TenantStatusRequest request = new TenantStatusRequest();
        request.setTenant(tenant);
        request.setAction(action);
        request.setReason(reason);
        request.setStatus(RequestStatus.PENDING_APPROVAL);
        request.setCreatedBy(userId);
        log.info("{} of tenant {} requested by {}", action, tenant.getCode(), userId);
        return TenantStatusRequestResponse.from(statusRequestRepository.save(request));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<TenantStatusRequestResponse> getStatusRequests(RequestStatus status, Pageable pageable) {
        Page<TenantStatusRequest> page = status == null ? statusRequestRepository.findAll(pageable)
                : statusRequestRepository.findByStatus(status, pageable);
        return page.map(TenantStatusRequestResponse::from);
    }

    @Override
    @Transactional
    public TenantStatusRequestResponse decideStatusRequest(UUID requestId, boolean approve, UUID userId) {
        TenantStatusRequest request = statusRequestRepository.findById(requestId)
                .orElseThrow(() -> new AfriException("Status request not found", ResponseEnum.NOT_FOUND));
        request.decide(userId, approve, LocalDateTime.now(clock));
        if (approve) {
            Tenant tenant = request.getTenant();
            switch (request.getAction()) {
                case SUSPEND -> tenant.suspend(request.getReason());
                case REACTIVATE -> tenant.reactivate();
                case TERMINATE -> tenant.terminate(request.getReason());
            }
            tenant.setUpdatedBy(userId);
            tenantRepository.save(tenant);
            log.info("Tenant {} {} (request {}, approved by {})", tenant.getCode(), tenant.getStatus(), requestId, userId);
            publish(switch (request.getAction()) {
                case SUSPEND -> TenantLifecycleEvent.Type.SUSPENDED;
                case REACTIVATE -> TenantLifecycleEvent.Type.REACTIVATED;
                case TERMINATE -> TenantLifecycleEvent.Type.TERMINATED;
            }, tenant, userId);
        }
        return TenantStatusRequestResponse.from(statusRequestRepository.save(request));
    }

    @Override
    @Transactional(readOnly = true)
    public TenantSettingsDto getSettings(UUID tenantId) {
        TenantSettings s = findSettings(tenantId);
        return new TenantSettingsDto(s.getBaseCurrency(), s.getTimeZone(), s.getLocaleDefault(),
                s.getFiscalYearStartMonth(), s.getInterestMethodDefault());
    }

    @Override
    @Transactional
    public TenantSettingsDto updateSettings(UUID tenantId, TenantSettingsDto dto) {
        validateSettings(dto);
        TenantSettings settings = findSettings(tenantId);
        applySettings(settings, dto);
        settingsRepository.save(settings);
        return getSettings(tenantId);
    }

    @Override
    @Transactional(readOnly = true)
    public TenantBrandingDto getBranding(UUID tenantId) {
        TenantBranding b = findBranding(tenantId);
        return new TenantBrandingDto(b.getLogoFileId(), b.getPrimaryColor(), b.getSecondaryColor(), b.getSmsSenderId(),
                b.getEmailFrom(), b.getCustomDomain());
    }

    @Override
    @Transactional
    public TenantBrandingDto updateBranding(UUID tenantId, TenantBrandingDto dto) {
        TenantBranding branding = findBranding(tenantId);
        applyBranding(branding, dto, tenantId);
        brandingRepository.save(branding);
        return getBranding(tenantId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TenantFeatureResponse> getFeatures(UUID tenantId) {
        Tenant tenant = findTenant(tenantId);
        Map<String, Boolean> enabled = new HashMap<>();
        featureRepository.findByTenantId(tenantId).forEach(f -> enabled.put(f.getFeatureCode(), f.getEnabled()));
        return new TreeSet<>(tenant.getPlan().getFeatures()).stream()
                .map(code -> new TenantFeatureResponse(code, enabled.getOrDefault(code, false)))
                .toList();
    }

    @Override
    @Transactional
    public List<TenantFeatureResponse> setFeature(UUID tenantId, FeatureToggleRequest request) {
        Tenant tenant = findTenant(tenantId);
        String code = request.getFeatureCode().toUpperCase(Locale.ROOT);
        if (!tenant.getPlan().getFeatures().contains(code)) {
            throw new AfriException("Feature " + code + " is not part of the " + tenant.getPlan().getCode() + " plan",
                    ResponseEnum.VALIDATION_ERROR);
        }
        TenantFeature feature = featureRepository.findByTenantIdAndFeatureCode(tenantId, code).orElseGet(() -> {
            TenantFeature f = new TenantFeature();
            f.setTenant(tenant);
            f.setFeatureCode(code);
            return f;
        });
        feature.setEnabled(request.getEnabled());
        featureRepository.save(feature);
        return getFeatures(tenantId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SubscriptionPlanResponse> getPlans() {
        return planRepository.findAll().stream().map(SubscriptionPlanResponse::from).toList();
    }

    private Tenant findTenant(UUID tenantId) {
        return tenantRepository.findById(tenantId)
                .orElseThrow(() -> new AfriException("Tenant not found", ResponseEnum.NOT_FOUND));
    }

    private TenantSettings findSettings(UUID tenantId) {
        findTenant(tenantId);
        return settingsRepository.findByTenantId(tenantId)
                .orElseThrow(() -> new AfriException("Tenant settings not found", ResponseEnum.NOT_FOUND));
    }

    private TenantBranding findBranding(UUID tenantId) {
        Tenant tenant = findTenant(tenantId);
        return brandingRepository.findByTenantId(tenantId).orElseGet(() -> {
            TenantBranding b = new TenantBranding();
            b.setTenant(tenant);
            return b;
        });
    }

    static void validateSettings(TenantSettingsDto s) {
        try {
            Currency.getInstance(s.getBaseCurrency());
        } catch (IllegalArgumentException e) {
            throw new AfriException("Unknown currency " + s.getBaseCurrency(), ResponseEnum.VALIDATION_ERROR);
        }
        try {
            ZoneId.of(s.getTimeZone());
        } catch (DateTimeException e) {
            throw new AfriException("Unknown time zone " + s.getTimeZone(), ResponseEnum.VALIDATION_ERROR);
        }
    }

    private static void applySettings(TenantSettings target, TenantSettingsDto s) {
        target.setBaseCurrency(s.getBaseCurrency());
        target.setTimeZone(s.getTimeZone());
        target.setLocaleDefault(s.getLocaleDefault());
        target.setFiscalYearStartMonth(s.getFiscalYearStartMonth());
        target.setInterestMethodDefault(s.getInterestMethodDefault());
    }

    private void applyBranding(TenantBranding target, TenantBrandingDto b, UUID tenantId) {
        if (b.getCustomDomain() != null && !b.getCustomDomain().isBlank() && tenantId != null
                && brandingRepository.existsByCustomDomainIgnoreCaseAndTenantIdNot(b.getCustomDomain(), tenantId)) {
            throw new AfriException("Domain " + b.getCustomDomain() + " is already used by another tenant", ResponseEnum.VALIDATION_ERROR);
        }
        target.setLogoFileId(b.getLogoFileId());
        target.setPrimaryColor(b.getPrimaryColor());
        target.setSecondaryColor(b.getSecondaryColor());
        target.setSmsSenderId(b.getSmsSenderId());
        target.setEmailFrom(b.getEmailFrom());
        String domain = b.getCustomDomain() == null || b.getCustomDomain().isBlank() ? null : b.getCustomDomain().trim().toLowerCase(Locale.ROOT);
        if (!Objects.equals(domain, target.getCustomDomain())) {
            target.setDomainVerifiedAt(null);
            target.setDomainVerificationToken(domain == null ? null : tz.com.microfinace.auth.services.SecureTokens.newToken().substring(0, 32));
        }
        target.setCustomDomain(domain);
    }

    private void publish(TenantLifecycleEvent.Type type, Tenant tenant, UUID actorId) {
        List<TenantLifecycleEvent.Administrator> admins = tenant.getAdministrators().stream()
                .map(a -> new TenantLifecycleEvent.Administrator(a.getName(), a.getEmail(), a.getPhone())).toList();
        eventPublisher.publishEvent(new TenantLifecycleEvent(type, tenant.getId(), tenant.getCode(), tenant.getStatus(),
                tenant.getContactName(), tenant.getContactEmail(), admins, actorId));
    }

    private static List<TenantAdministrator> administrators(CreateTenantRequest request) {
        List<TenantAdministrator> admins = new ArrayList<>();
        Set<String> emails = new HashSet<>();
        for (AdministratorDto a : request.getAdministrators() == null ? List.<AdministratorDto>of() : request.getAdministrators()) {
            String email = a.getEmail().trim().toLowerCase(Locale.ROOT);
            if (!emails.add(email)) {
                throw new AfriException("Administrator " + email + " is listed twice", ResponseEnum.VALIDATION_ERROR);
            }
            admins.add(new TenantAdministrator(a.getName().trim(), email, a.getPhone()));
        }
        return admins;
    }

    private static void requireUser(UUID userId) {
        if (userId == null) {
            throw new AfriException("User could not be identified", ResponseEnum.AUTH_ERROR);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.Optional<UUID> activeIdByCode(String code) {
        if (code == null || code.isBlank()) return java.util.Optional.empty();
        return tenantRepository.findByCodeIgnoreCase(code.trim()).filter(t -> t.getStatus() == TenantStatus.ACTIVE).map(Tenant::getId);
    }
}
