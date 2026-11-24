package tz.com.microfinace.tax.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.tax.entities.TaxLine;

import java.util.List;
import java.util.UUID;

public interface TaxLineRepository extends JpaRepository<TaxLine, UUID> {
    boolean existsByJournalEntryId(UUID journalEntryId);

    List<TaxLine> findByJournalEntryId(UUID journalEntryId);

    List<TaxLine> findByTenantIdAndPeriodOrderByBusinessDate(UUID tenantId, String period);

    List<TaxLine> findByTenantIdAndPeriodAndTaxType(UUID tenantId, String period, tz.com.microfinace.tax.entities.TaxRule.TaxType taxType);
}
