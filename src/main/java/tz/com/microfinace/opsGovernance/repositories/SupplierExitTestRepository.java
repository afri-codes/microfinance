package tz.com.microfinace.opsGovernance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.opsGovernance.entities.SupplierExitTest;

import java.util.List;
import java.util.UUID;

public interface SupplierExitTestRepository extends JpaRepository<SupplierExitTest, UUID> {
    List<SupplierExitTest> findBySupplierIdOrderByStartedAtDesc(UUID supplierId);
}
