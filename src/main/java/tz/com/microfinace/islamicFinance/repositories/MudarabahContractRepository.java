package tz.com.microfinace.islamicFinance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.islamicFinance.entities.MudarabahContract;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MudarabahContractRepository extends JpaRepository<MudarabahContract, UUID> {
    Optional<MudarabahContract> findByIdAndTenantId(UUID id, UUID tenantId);

    List<MudarabahContract> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    boolean existsByTenantIdAndContractNo(UUID tenantId, String contractNo);
}
