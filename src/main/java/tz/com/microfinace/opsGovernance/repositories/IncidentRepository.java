package tz.com.microfinace.opsGovernance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.opsGovernance.entities.Incident;

import java.util.UUID;

public interface IncidentRepository extends JpaRepository<Incident, UUID> {
    boolean existsByIncidentNo(String incidentNo);

    java.util.List<Incident> findByStatusNotOrderByDetectedAtDesc(tz.com.microfinace.opsGovernance.entities.IncidentStatus status);

    java.util.List<Incident> findTop100ByOrderByDetectedAtDesc();

    /** Open incidents raised by the system for the same thing (no duplicates while one is open). */
    java.util.Optional<Incident> findFirstByAutomaticTrueAndTitleAndStatusNot(String title, tz.com.microfinace.opsGovernance.entities.IncidentStatus status);

    @org.springframework.data.jpa.repository.Query("select i from Incident i join i.affectedTenants t where t = :tenant and i.major = true order by i.detectedAt desc")
    java.util.List<Incident> majorAffecting(@org.springframework.data.repository.query.Param("tenant") UUID tenantId);

    java.util.List<Incident> findByCategoryAndStartedAtAfter(tz.com.microfinace.opsGovernance.entities.IncidentCategory category, java.time.LocalDateTime since);

    java.util.List<Incident> findByMajorTrueAndResolvedAtNotNull();
}
