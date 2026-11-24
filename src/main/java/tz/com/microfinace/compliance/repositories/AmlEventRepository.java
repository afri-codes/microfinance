package tz.com.microfinace.compliance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.compliance.entities.AmlEvent;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface AmlEventRepository extends JpaRepository<AmlEvent, UUID> {
    /** The customer's monitored transactions since a time (the look-back of the scenarios). */
    List<AmlEvent> findByTenantIdAndCustomerIdAndOccurredAtAfter(UUID tenantId, UUID customerId, LocalDateTime since);

    long countByTenantIdAndOccurredAtAfter(UUID tenantId, LocalDateTime since);

    List<AmlEvent> findByTenantIdAndReference(UUID tenantId, String reference);

    List<AmlEvent> findByTenantIdAndCustomerIdAndOccurredAtBetweenOrderByOccurredAt(UUID tenantId, UUID customerId, LocalDateTime from, LocalDateTime to);
}
