package tz.com.microfinace.agency.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.agency.entities.AgentCommission;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentCommissionRepository extends JpaRepository<AgentCommission, UUID> {
    boolean existsByAgentIdAndMonth(UUID agentId, String month);

    List<AgentCommission> findByAgentIdOrderByMonthDesc(UUID agentId);
}
