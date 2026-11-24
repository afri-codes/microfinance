package tz.com.microfinace.accounting.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.accounting.entities.FiscalPeriod;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface FiscalPeriodRepository extends JpaRepository<FiscalPeriod, UUID> {
    Optional<FiscalPeriod> findByTenantIdAndPeriod(UUID tenantId, String period);

    List<FiscalPeriod> findByTenantIdOrderByPeriodDesc(UUID tenantId);
}
