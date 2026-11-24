package tz.com.microfinace.opsGovernance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.opsGovernance.entities.SupplierAssessment;

import java.util.List;
import java.util.UUID;

public interface SupplierAssessmentRepository extends JpaRepository<SupplierAssessment, UUID> {
    List<SupplierAssessment> findBySupplierIdOrderByCreatedAtDesc(UUID supplierId);
}
