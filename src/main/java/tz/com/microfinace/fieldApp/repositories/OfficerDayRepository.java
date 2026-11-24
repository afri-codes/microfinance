package tz.com.microfinace.fieldApp.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.fieldApp.entities.OfficerDay;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OfficerDayRepository extends JpaRepository<OfficerDay, UUID> {
    Optional<OfficerDay> findByTenantIdAndOfficerIdAndPlanDate(UUID tenantId, UUID officerId, LocalDate planDate);

    List<OfficerDay> findByTenantIdAndPlanDate(UUID tenantId, LocalDate planDate);
}
