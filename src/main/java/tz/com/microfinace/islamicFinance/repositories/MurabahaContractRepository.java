package tz.com.microfinace.islamicFinance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.islamicFinance.entities.MurabahaContract;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MurabahaContractRepository extends JpaRepository<MurabahaContract, UUID> {
    Optional<MurabahaContract> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndContractNo(UUID tenantId, String contractNo);

    Optional<MurabahaContract> findFirstByTenantIdAndApplicationIdAndStatusNot(UUID tenantId, UUID applicationId, MurabahaContract.Status status);

    Optional<MurabahaContract> findFirstByTenantIdAndLoanId(UUID tenantId, UUID loanId);

    List<MurabahaContract> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    List<MurabahaContract> findByTenantIdAndStatusOrderByCreatedAtDesc(UUID tenantId, MurabahaContract.Status status);

    List<MurabahaContract> findByTenantIdAndStatusIn(UUID tenantId, Collection<MurabahaContract.Status> statuses);
}
