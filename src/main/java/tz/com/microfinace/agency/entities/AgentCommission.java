package tz.com.microfinace.agency.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** An agent's commission statement for a month (BP-73 step 5), paid into its e-float. */
@Getter
@Setter
@Entity
@Table(name = "agent_commissions", uniqueConstraints = @UniqueConstraint(name = "uq_agent_commission_month", columnNames = {"agent_id", "month"}))
public class AgentCommission extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "agent_id", nullable = false)
    private UUID agentId;
    /** yyyy-MM */
    @Column(nullable = false, length = 7)
    private String month;
    @Column(name = "transactions", nullable = false)
    private int transactions;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal volume;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
}
