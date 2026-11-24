package tz.com.microfinace.agency.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** What agent monitoring found (BP-73 steps 2 and 6): split transactions, unusual hours, low float. */
@Getter
@Setter
@Entity
@Table(name = "agent_risk_events", uniqueConstraints = @UniqueConstraint(name = "uq_agent_risk_key", columnNames = {"tenant_id", "dedupe_key"}))
public class AgentRiskEvent extends BaseEntity<UUID> {
    public enum Kind { SPLIT_TRANSACTIONS, UNUSUAL_HOURS, LOW_FLOAT }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "agent_id", nullable = false)
    private UUID agentId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 25)
    private Kind kind;
    @Column(name = "dedupe_key", nullable = false, length = 200)
    private String dedupeKey;
    @Column(nullable = false, length = 1000)
    private String detail;
    /** What the system did: SUSPENDED, ALERTED. */
    @Column(nullable = false, length = 20)
    private String action;
}
