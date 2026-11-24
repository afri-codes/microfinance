package tz.com.microfinace.agency.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** A movement of an agent's e-float (account 2490): positive raises what the institution owes the agent. */
@Getter
@Setter
@Entity
@Table(name = "agent_float_entries", indexes = @Index(name = "ix_agent_float_agent", columnList = "agent_id"))
public class AgentFloatEntry extends BaseEntity<UUID> {
    public enum Kind { TOP_UP, WITHDRAWAL, CASH_IN, CASH_OUT, COMMISSION }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "agent_id", nullable = false)
    private UUID agentId;
    @Column(nullable = false, length = 3)
    private String currency;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Kind kind;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(length = 100)
    private String reference;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
}
