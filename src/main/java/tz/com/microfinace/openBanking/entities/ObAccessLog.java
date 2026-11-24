package tz.com.microfinace.openBanking.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** Every third-party call (BP-60 step 4): who, under which consent, what, and whether it was allowed. */
@Getter
@Setter
@Entity
@Table(name = "ob_access_log", indexes = {@Index(name = "ix_ob_access_client", columnList = "client_id, created_at"), @Index(name = "ix_ob_access_consent", columnList = "consent_id")})
public class ObAccessLog extends BaseEntity<UUID> {
    @Column(name = "client_id", length = 60)
    private String clientId;
    @Column(name = "consent_id")
    private UUID consentId;
    @Column(name = "tenant_id")
    private UUID tenantId;
    @Column(nullable = false, length = 8)
    private String method;
    @Column(nullable = false, length = 200)
    private String path;
    @Column(nullable = false)
    private int status;
    @Column(length = 200)
    private String error;
}
