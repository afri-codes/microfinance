package tz.com.microfinace.integration.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Where an integration's calls go (BP-75, BP-76 exit plans): a primary and a secondary provider endpoint for a service
 * (credit bureau, payment rail, tax authority), for one institution or for all. After a run of failures the route
 * switches to the secondary; after a cool-off it tries the primary again and switches back when it answers. A person can
 * pin it to either side (an exit test, a planned outage).
 */
@Entity
@Table(name = "provider_routes", uniqueConstraints = @UniqueConstraint(name = "uq_provider_routes", columnNames = {"service", "tenant_scope"}))
@Getter
@Setter
@NoArgsConstructor
public class ProviderRoute extends BaseEntity<UUID> {
    public enum Side { PRIMARY, SECONDARY }

    public enum Mode { AUTO, FORCED }

    /** credit-bureau, payment-rail, tax-authority. */
    @Column(nullable = false, length = 40)
    private String service;
    /** The institution, or "ALL". */
    @Column(name = "tenant_scope", nullable = false, length = 40)
    private String tenantScope;
    @Column(name = "primary_url", length = 300)
    private String primaryUrl;
    @Column(name = "secondary_url", nullable = false, length = 300)
    private String secondaryUrl;
    @Column(name = "primary_supplier_id")
    private UUID primarySupplierId;
    @Column(name = "secondary_supplier_id")
    private UUID secondarySupplierId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Side active = Side.PRIMARY;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Mode mode = Mode.AUTO;
    @Column(name = "failure_threshold", nullable = false)
    private int failureThreshold = 3;
    @Column(name = "retry_primary_seconds", nullable = false)
    private int retryPrimarySeconds = 300;
    @Column(name = "consecutive_failures", nullable = false)
    private int consecutiveFailures;
    @Column(name = "switched_at")
    private LocalDateTime switchedAt;
    @Column(name = "switch_reason", length = 500)
    private String switchReason;
    @Column(name = "last_error", length = 500)
    private String lastError;
    @Column(name = "primary_calls", nullable = false)
    private long primaryCalls;
    @Column(name = "secondary_calls", nullable = false)
    private long secondaryCalls;
    @Column(name = "failed_calls", nullable = false)
    private long failedCalls;
}
