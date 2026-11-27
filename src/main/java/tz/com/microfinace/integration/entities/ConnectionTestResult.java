package tz.com.microfinace.integration.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** One connection test of an integration endpoint (BP-01 step 9): reachable or not, how fast, and why it failed. */
@Entity
@Table(name = "integration_connection_tests", indexes = @Index(name = "ix_conn_test", columnList = "tenant_id, integration, created_at"))
@Getter
@Setter
@NoArgsConstructor
public class ConnectionTestResult extends BaseEntity<UUID> {
    @Column(name = "tenant_id")
    private UUID tenantId;
    @Column(nullable = false, length = 40)
    private String integration;
    @Column(nullable = false, length = 500)
    private String url;
    @Column(nullable = false)
    private boolean ok;
    @Column(name = "http_status")
    private Integer httpStatus;
    @Column(name = "latency_ms")
    private Long latencyMs;
    @Column(length = 500)
    private String error;
}
