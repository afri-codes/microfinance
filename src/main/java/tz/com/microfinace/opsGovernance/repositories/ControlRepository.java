package tz.com.microfinace.opsGovernance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.opsGovernance.entities.Control;

import java.util.UUID;

public interface ControlRepository extends JpaRepository<Control, UUID> {
    java.util.Optional<Control> findByCode(String code);

    java.util.List<Control> findAllByOrderByCode();
}
