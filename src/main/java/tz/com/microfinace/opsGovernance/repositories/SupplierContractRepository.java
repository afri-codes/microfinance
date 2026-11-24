package tz.com.microfinace.opsGovernance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.opsGovernance.entities.SupplierContract;

import java.util.List;
import java.util.UUID;

public interface SupplierContractRepository extends JpaRepository<SupplierContract, UUID> {
    List<SupplierContract> findBySupplierIdOrderByStartsOnDesc(UUID supplierId);
}
