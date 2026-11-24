package tz.com.microfinace.openBanking.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.openBanking.entities.ObConsent;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ObConsentRepository extends JpaRepository<ObConsent, UUID> {
    Optional<ObConsent> findByIdAndTenantId(UUID id, UUID tenantId);

    List<ObConsent> findByTenantIdAndCustomerIdOrderByCreatedAtDesc(UUID tenantId, UUID customerId);

    boolean existsByConsentNo(String consentNo);
}
