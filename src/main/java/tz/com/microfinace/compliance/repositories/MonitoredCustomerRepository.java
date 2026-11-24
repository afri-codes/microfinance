package tz.com.microfinace.compliance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.compliance.entities.MonitoredCustomer;

import java.time.LocalDate;
import java.util.UUID;

public interface MonitoredCustomerRepository extends JpaRepository<MonitoredCustomer, UUID> {
    boolean existsByTenantIdAndCustomerIdAndUntilGreaterThanEqual(UUID tenantId, UUID customerId, LocalDate on);
}
