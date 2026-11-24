package tz.com.microfinace.agency.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.agency.entities.AgentFloatEntry;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentFloatEntryRepository extends JpaRepository<AgentFloatEntry, UUID> {
    @org.springframework.data.jpa.repository.Query("select coalesce(sum(e.amount), 0) from AgentFloatEntry e where e.agentId = ?1")
    BigDecimal balance(UUID agentId);

    @org.springframework.data.jpa.repository.Query("select e.currency, coalesce(sum(e.amount), 0) from AgentFloatEntry e where e.tenantId = ?1 group by e.currency")
    List<Object[]> totalsByCurrency(UUID tenantId);
}
