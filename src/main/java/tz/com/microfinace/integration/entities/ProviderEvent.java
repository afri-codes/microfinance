package tz.com.microfinace.integration.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** What happened on a provider route: failures, failovers, failbacks, a person pinning it. */
@Entity
@Table(name = "provider_events", indexes = @Index(name = "ix_provider_events_route", columnList = "route_id, created_at"))
@Getter
@Setter
@NoArgsConstructor
public class ProviderEvent extends BaseEntity<UUID> {
    public enum Kind { FAILURE, FAILOVER, FAILBACK, FORCED, AUTO_RESTORED }

    @Column(name = "route_id", nullable = false)
    private UUID routeId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Kind kind;
    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private ProviderRoute.Side side;
    @Column(length = 500)
    private String detail;
}
