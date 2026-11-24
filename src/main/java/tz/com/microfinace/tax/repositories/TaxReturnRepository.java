package tz.com.microfinace.tax.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.tax.entities.TaxReturn;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TaxReturnRepository extends JpaRepository<TaxReturn, UUID> {
    Optional<TaxReturn> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<TaxReturn> findByTenantIdAndPeriodAndTaxType(UUID tenantId, String period, tz.com.microfinace.tax.entities.TaxRule.TaxType taxType);

    List<TaxReturn> findByTenantIdOrderByPeriodDesc(UUID tenantId);
}
