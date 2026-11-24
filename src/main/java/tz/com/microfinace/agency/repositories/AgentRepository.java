package tz.com.microfinace.agency.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.agency.entities.Agent;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentRepository extends JpaRepository<Agent, UUID> {
    Optional<Agent> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndCode(UUID tenantId, String code);

    List<Agent> findByTenantIdOrderByCode(UUID tenantId);

    List<Agent> findByTenantIdAndStatus(UUID tenantId, Agent.Status status);
}
