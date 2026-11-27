package tz.com.microfinace.integration.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.integration.entities.ConnectionTestResult;

import java.util.List;
import java.util.UUID;

public interface ConnectionTestResultRepository extends JpaRepository<ConnectionTestResult, UUID> {
    List<ConnectionTestResult> findTop50ByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
