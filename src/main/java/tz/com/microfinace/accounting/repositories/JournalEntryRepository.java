package tz.com.microfinace.accounting.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.accounting.entities.JournalEntry;
import tz.com.microfinace.accounting.entities.JournalSource;
import tz.com.microfinace.accounting.entities.JournalStatus;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface JournalEntryRepository extends JpaRepository<JournalEntry, UUID> {
    Optional<JournalEntry> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<JournalEntry> findByTenantIdAndSourceEventId(UUID tenantId, String sourceEventId);

    boolean existsByTenantIdAndEntryNo(UUID tenantId, String entryNo);

    boolean existsByReversalOfIdAndStatusIn(UUID reversalOfId, java.util.Collection<JournalStatus> statuses);

    boolean existsByTenantIdAndStatusAndBusinessDateBetween(UUID tenantId, JournalStatus status, LocalDate from, LocalDate to);

    @Query("select e from JournalEntry e where e.tenantId = :tenantId and (:status is null or e.status = :status)"
            + " and (:source is null or e.source = :source) and e.businessDate between :from and :to"
            + " order by e.businessDate desc, e.createdAt desc")
    Page<JournalEntry> search(@Param("tenantId") UUID tenantId, @Param("status") JournalStatus status, @Param("source") JournalSource source,
                              @Param("from") LocalDate from, @Param("to") LocalDate to, Pageable pageable);
}
