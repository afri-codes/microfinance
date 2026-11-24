package tz.com.microfinace.agency.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.agency.entities.AgentTransaction;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentTransactionRepository extends JpaRepository<AgentTransaction, UUID> {
    Optional<AgentTransaction> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndTransactionNo(UUID tenantId, String transactionNo);

    List<AgentTransaction> findByAgentIdAndCreatedAtAfterOrderByCreatedAt(UUID agentId, LocalDateTime after);

    List<AgentTransaction> findByAgentIdAndStatusAndCompletedAtBetween(UUID agentId, AgentTransaction.Status status, LocalDateTime from, LocalDateTime to);

    List<AgentTransaction> findByTenantIdAndStatus(UUID tenantId, AgentTransaction.Status status);

    List<AgentTransaction> findByAgentIdOrderByCreatedAtDesc(UUID agentId);
}
