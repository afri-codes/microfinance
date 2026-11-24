package tz.com.microfinace.tenant.services;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import tz.com.microfinace.tenant.dto.*;
import tz.com.microfinace.tenant.entities.RequestStatus;
import tz.com.microfinace.tenant.entities.StatusAction;
import tz.com.microfinace.tenant.entities.TenantStatus;

import java.util.List;
import java.util.UUID;

public interface TenantService {

    /** Maker step: the tenant stays PENDING until another platform admin activates it. */
    TenantResponse createTenant(CreateTenantRequest request, UUID userId);

    TenantResponse updateTenant(UUID tenantId, UpdateTenantRequest request);

    TenantResponse getTenant(UUID tenantId);

    Page<TenantResponse> getTenants(TenantStatus status, Pageable pageable);

    /** Checker step: refused when the activator created the tenant. */
    TenantResponse activateTenant(UUID tenantId, UUID userId);

    /** Maker step for a suspension or reactivation; nothing changes until approved. */
    TenantStatusRequestResponse requestStatusChange(UUID tenantId, StatusAction action, String reason, UUID userId);

    Page<TenantStatusRequestResponse> getStatusRequests(RequestStatus status, Pageable pageable);

    /** Checker step for a status request; refused when the approver made the request. */
    TenantStatusRequestResponse decideStatusRequest(UUID requestId, boolean approve, UUID userId);

    TenantSettingsDto getSettings(UUID tenantId);

    TenantSettingsDto updateSettings(UUID tenantId, TenantSettingsDto settings);

    TenantBrandingDto getBranding(UUID tenantId);

    TenantBrandingDto updateBranding(UUID tenantId, TenantBrandingDto branding);

    /** Every feature the tenant's plan offers, with whether it is on. */
    List<TenantFeatureResponse> getFeatures(UUID tenantId);

    List<TenantFeatureResponse> setFeature(UUID tenantId, FeatureToggleRequest request);

    List<SubscriptionPlanResponse> getPlans();

    /** An active institution by its code (the customer app and USSD name their institution). */
    java.util.Optional<UUID> activeIdByCode(String code);
}
