package tz.com.microfinace.localisation.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.localisation.entities.CustomerAccessibility;

import java.util.Optional;
import java.util.UUID;

public interface CustomerAccessibilityRepository extends JpaRepository<CustomerAccessibility, UUID> {
    Optional<CustomerAccessibility> findByTenantIdAndCustomerId(UUID tenantId, UUID customerId);
}
