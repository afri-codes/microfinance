package tz.com.microfinace.compliance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import tz.com.microfinace.audit.entities.NotAudited;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** A monitored transaction (BP-61 step 1): the history that velocity, structuring and in-and-out scenarios look back on. */
@Entity
@NotAudited // one row per transaction; the alerts are audited
@Table(name = "aml_events", indexes = {@Index(name = "ix_aml_events_customer", columnList = "tenant_id, customer_id, occurred_at"),
        @Index(name = "ix_aml_events_reference", columnList = "tenant_id, reference")})
@Getter
@Setter
@NoArgsConstructor
public class AmlEvent extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(nullable = false, length = 200)
    private String reference;
    /** SAVINGS_DEPOSIT, SAVINGS_WITHDRAWAL, LOAN_DISBURSEMENT, LOAN_REPAYMENT. */
    @Column(nullable = false, length = 40)
    private String type;
    @Column(nullable = false)
    private boolean outbound;
    @Column(nullable = false, length = 20)
    private String channel;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "amount_base", nullable = false, precision = 19, scale = 2)
    private BigDecimal amountBase;
    @Column(name = "occurred_at", nullable = false)
    private LocalDateTime occurredAt;
    @Column(nullable = false)
    private int score;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private AmlOutcome outcome;
    @Column(name = "rule_version", nullable = false)
    private int ruleVersion;
}
