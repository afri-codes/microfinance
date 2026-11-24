package tz.com.microfinace.localisation.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/**
 * A customer's accessibility needs, as they told the institution (E-39, client protection): they decide how key facts
 * are delivered (read aloud or recorded for someone who cannot read; in writing for someone who cannot hear).
 */
@Entity
@Table(name = "loc_customer_accessibility", uniqueConstraints = @UniqueConstraint(name = "uq_loc_customer_accessibility", columnNames = {"tenant_id", "customer_id"}))
@Getter
@Setter
@NoArgsConstructor
public class CustomerAccessibility extends BaseEntity<UUID> {
    public enum Need { VISUAL, HEARING, LITERACY, SPEECH, MOBILITY }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    /** Comma-separated {@link Need}s. */
    @Column(nullable = false, length = 100)
    private String needs;
    /** E.g. "brings her son to read", "sign language interpreter". */
    @Column(length = 300)
    private String support;
    @Column(name = "recorded_with_consent", nullable = false)
    private boolean recordedWithConsent;
}
