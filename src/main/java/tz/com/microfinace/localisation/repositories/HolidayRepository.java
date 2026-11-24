package tz.com.microfinace.localisation.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.localisation.entities.Holiday;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface HolidayRepository extends JpaRepository<Holiday, UUID> {
    List<Holiday> findByTenantIdAndDateBetweenOrderByDate(UUID tenantId, LocalDate from, LocalDate to);

    boolean existsByTenantIdAndDate(UUID tenantId, LocalDate date);

    Optional<Holiday> findByIdAndTenantId(UUID id, UUID tenantId);
}
