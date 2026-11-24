package tz.com.microfinace.selfService.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.selfService.entities.CustomerCredential;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CustomerCredentialRepository extends JpaRepository<CustomerCredential, UUID> {
    Optional<CustomerCredential> findByTenantIdAndCustomerId(UUID tenantId, UUID customerId);

    Optional<CustomerCredential> findByUserId(UUID userId);
}
