package tz.com.microfinace.agency.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.agency.entities.AgentRiskEvent;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentRiskEventRepository extends JpaRepository<AgentRiskEvent, UUID> {
    boolean existsByTenantIdAndDedupeKey(UUID tenantId, String dedupeKey);

    List<AgentRiskEvent> findByAgentIdOrderByCreatedAtDesc(UUID agentId);
}
