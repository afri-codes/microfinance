package tz.com.microfinace.tax.repositories;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tz.com.microfinace.tax.entities.FiscalReceipt;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FiscalReceiptRepository extends JpaRepository<FiscalReceipt, UUID> {
    Optional<FiscalReceipt> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<FiscalReceipt> findByJournalEntryId(UUID journalEntryId);

    List<FiscalReceipt> findByTenantIdAndBusinessDateBetweenOrderByBusinessDateDesc(UUID tenantId, LocalDate from, LocalDate to);

    @Query("select r.id from FiscalReceipt r where r.status in (tz.com.microfinace.tax.entities.FiscalReceipt.Status.PENDING, "
            + "tz.com.microfinace.tax.entities.FiscalReceipt.Status.FAILED) and (r.nextAttemptAt is null or r.nextAttemptAt <= :now) order by r.createdAt")
    List<UUID> due(@Param("now") LocalDateTime now, Pageable page);
}
