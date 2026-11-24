package tz.com.microfinace.payroll.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.payroll.entities.DeductionLine;

import java.util.List;
import java.util.UUID;

public interface DeductionLineRepository extends JpaRepository<DeductionLine, UUID> {
    List<DeductionLine> findByScheduleIdOrderByStaffNo(UUID scheduleId);
}
