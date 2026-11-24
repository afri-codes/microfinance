package tz.com.microfinace.privacy.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.privacy.entities.ConsentRecord;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConsentRecordRepository extends JpaRepository<ConsentRecord, UUID> {
    List<ConsentRecord> findByTenantIdAndCustomerIdOrderByCreatedAtDesc(UUID tenantId, UUID customerId);

    Optional<ConsentRecord> findFirstByTenantIdAndCustomerIdAndPurposeCodeOrderByCreatedAtDesc(UUID tenantId, UUID customerId, String purposeCode);
}
