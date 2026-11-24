package tz.com.microfinace.selfService.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.selfService.entities.CustomerOtp;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CustomerOtpRepository extends JpaRepository<CustomerOtp, UUID> {
    Optional<CustomerOtp> findByIdAndTenantId(UUID id, UUID tenantId);

    long countByTenantIdAndCustomerIdAndCreatedAtAfter(UUID tenantId, UUID customerId, java.time.LocalDateTime after);
}
