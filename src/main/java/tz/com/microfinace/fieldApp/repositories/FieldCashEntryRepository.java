package tz.com.microfinace.fieldApp.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.fieldApp.entities.FieldCashEntry;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FieldCashEntryRepository extends JpaRepository<FieldCashEntry, UUID> {
    @org.springframework.data.jpa.repository.Query("select coalesce(sum(e.amount), 0) from FieldCashEntry e where e.tenantId = ?1 and e.officerId = ?2 and e.currency = ?3")
    BigDecimal cashInHand(UUID tenantId, UUID officerId, String currency);

    @org.springframework.data.jpa.repository.Query("select e.currency, coalesce(sum(e.amount), 0) from FieldCashEntry e where e.tenantId = ?1 group by e.currency")
    List<Object[]> totalsByCurrency(UUID tenantId);

    boolean existsByTenantIdAndReceiptNo(UUID tenantId, String receiptNo);

    List<FieldCashEntry> findByTenantIdAndOfficerIdAndOccurredAtBetween(UUID tenantId, UUID officerId, LocalDateTime from, LocalDateTime to);

    List<FieldCashEntry> findByTenantIdAndOccurredAtBetween(UUID tenantId, LocalDateTime from, LocalDateTime to);
}
