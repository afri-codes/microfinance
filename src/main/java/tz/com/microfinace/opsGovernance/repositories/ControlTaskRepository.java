package tz.com.microfinace.opsGovernance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.opsGovernance.entities.ControlTask;

import java.util.UUID;

public interface ControlTaskRepository extends JpaRepository<ControlTask, UUID> {
    java.util.List<ControlTask> findByControlIdAndClosedAtIsNull(UUID controlId);

    java.util.List<ControlTask> findByClosedAtIsNullOrderByDueOn();
}
