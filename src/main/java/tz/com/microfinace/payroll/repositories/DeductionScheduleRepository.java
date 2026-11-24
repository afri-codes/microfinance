package tz.com.microfinace.payroll.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.payroll.entities.DeductionSchedule;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DeductionScheduleRepository extends JpaRepository<DeductionSchedule, UUID> {
    Optional<DeductionSchedule> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<DeductionSchedule> findByEmployerIdAndPeriod(UUID employerId, String period);

    List<DeductionSchedule> findByEmployerIdOrderByPeriodDesc(UUID employerId);
}
