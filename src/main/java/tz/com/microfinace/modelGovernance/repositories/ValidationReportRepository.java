package tz.com.microfinace.modelGovernance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.modelGovernance.entities.ValidationReport;

import java.util.List;
import java.util.UUID;

public interface ValidationReportRepository extends JpaRepository<ValidationReport, UUID> {
    List<ValidationReport> findByVersionIdOrderByCreatedAtDesc(UUID versionId);
}
