package tz.com.microfinace.loans.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.loans.entities.FieldVerification;

import java.util.List;
import java.util.UUID;

public interface FieldVerificationRepository extends JpaRepository<FieldVerification, UUID> {
    List<FieldVerification> findByTenantIdAndApplicationIdOrderByCreatedAt(UUID tenantId, UUID applicationId);
}
