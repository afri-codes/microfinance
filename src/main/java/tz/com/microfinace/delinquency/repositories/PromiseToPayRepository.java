package tz.com.microfinace.delinquency.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.delinquency.entities.PromiseToPay;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface PromiseToPayRepository extends JpaRepository<PromiseToPay, UUID> {
    List<PromiseToPay> findByCaseIdOrderByMadeAt(UUID caseId);

    List<PromiseToPay> findByTenantIdAndStatus(UUID tenantId, PromiseToPay.Status status);

    List<PromiseToPay> findByTenantIdAndMadeAtBetween(UUID tenantId, LocalDateTime from, LocalDateTime to);
}
