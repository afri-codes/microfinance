package tz.com.microfinace.openBanking.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A registered client of a partner (FAPI 2.0): its public keys (JWKS) for private_key_jwt, redirect URIs, the scopes
 * it may ask for, and its webhook endpoint. A SANDBOX client reaches sandbox institutions only; a PRODUCTION client
 * is registered after the partner passed conformance.
 */
@Getter
@Setter
@Entity
@Table(name = "api_clients", uniqueConstraints = @UniqueConstraint(name = "uq_api_client_id", columnNames = "client_id"))
public class ApiClient extends BaseEntity<UUID> {
    public enum Environment { SANDBOX, PRODUCTION }

    public enum Status { ACTIVE, SUSPENDED, REVOKED }

    @Column(name = "partner_id", nullable = false)
    private UUID partnerId;
    @Column(name = "client_id", nullable = false, length = 60)
    private String clientId;
    @Column(nullable = false, length = 150)
    private String name;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Environment environment;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.ACTIVE;
    @Column(nullable = false, columnDefinition = "text")
    private String jwks;
    /** Space-separated. */
    @Column(name = "redirect_uris", nullable = false, length = 2000)
    private String redirectUris;
    /** Space-separated. */
    @Column(nullable = false, length = 500)
    private String scopes;
    @Column(name = "webhook_url", length = 300)
    private String webhookUrl;
    @Column(name = "conformance_passed_at")
    private LocalDateTime conformancePassedAt;
    @Column(name = "conformance_report", length = 2000)
    private String conformanceReport;
    @Column(name = "last_token_at")
    private LocalDateTime lastTokenAt;
}
