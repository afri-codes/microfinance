package tz.com.microfinace.channelGateway.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** A USSD session (BP-72): who dialled, when, and what it did; used for the timeout and to make a payment once. */
@Getter
@Setter
@Entity
@Table(name = "ussd_sessions", uniqueConstraints = @UniqueConstraint(name = "uq_ussd_session", columnNames = {"tenant_id", "session_id"}))
public class UssdSession extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "session_id", nullable = false, length = 100)
    private String sessionId;
    @Column(name = "msisdn_masked", length = 20)
    private String msisdnMasked;
    @Column(name = "customer_id")
    private UUID customerId;
    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;
    @Column(name = "last_input_at")
    private LocalDateTime lastInputAt;
    @Column(name = "steps")
    private int steps;
    @Column(name = "outcome", length = 100)
    private String outcome;
}
