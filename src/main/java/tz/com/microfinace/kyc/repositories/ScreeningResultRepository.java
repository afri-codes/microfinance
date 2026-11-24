package tz.com.microfinace.kyc.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.kyc.entities.ScreeningResult;
import tz.com.microfinace.kyc.entities.ScreeningStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ScreeningResultRepository extends JpaRepository<ScreeningResult, UUID> {
    Optional<ScreeningResult> findByIdAndTenantId(UUID id, UUID tenantId);

    Page<ScreeningResult> findByTenantIdAndStatus(UUID tenantId, ScreeningStatus status, Pageable pageable);

    List<ScreeningResult> findByCustomerId(UUID customerId);

    boolean existsByCustomerIdAndWatchlistEntryId(UUID customerId, UUID watchlistEntryId);
}
