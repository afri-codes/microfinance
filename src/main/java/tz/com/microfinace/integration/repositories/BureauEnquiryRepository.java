package tz.com.microfinace.integration.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.integration.entities.BureauEnquiry;
import tz.com.microfinace.integration.entities.EnquiryStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BureauEnquiryRepository extends JpaRepository<BureauEnquiry, UUID> {
    Optional<BureauEnquiry> findFirstByTenantIdAndCustomerIdAndStatusOrderByCreatedAtDesc(UUID tenantId, UUID customerId, EnquiryStatus status);

    List<BureauEnquiry> findTop20ByTenantIdAndCustomerIdOrderByCreatedAtDesc(UUID tenantId, UUID customerId);
}
