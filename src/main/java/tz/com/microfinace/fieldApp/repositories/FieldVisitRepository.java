package tz.com.microfinace.fieldApp.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.fieldApp.entities.FieldVisit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FieldVisitRepository extends JpaRepository<FieldVisit, UUID> {
    Optional<FieldVisit> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<FieldVisit> findFirstByTenantIdAndClientId(UUID tenantId, String clientId);

    Optional<FieldVisit> findFirstByTenantIdAndCustomerIdAndInLatIsNotNullOrderByCheckInAt(UUID tenantId, UUID customerId);

    List<FieldVisit> findByTenantIdAndOfficerIdAndCheckInAtBetween(UUID tenantId, UUID officerId, LocalDateTime from, LocalDateTime to);
}
