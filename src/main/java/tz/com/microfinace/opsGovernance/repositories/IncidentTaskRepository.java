package tz.com.microfinace.opsGovernance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.opsGovernance.entities.IncidentTask;

import java.util.UUID;

public interface IncidentTaskRepository extends JpaRepository<IncidentTask, UUID> {
    java.util.List<IncidentTask> findByIncidentIdOrderByCreatedAt(UUID incidentId);
}
