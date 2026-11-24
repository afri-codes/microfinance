package tz.com.microfinace.fieldApp.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** Field app controls of an institution (BP-31): cash-in-hand limit, offline data expiry, fraud thresholds. */
@Getter
@Setter
@Entity
@Table(name = "field_settings", uniqueConstraints = @UniqueConstraint(name = "uq_field_settings_tenant", columnNames = "tenant_id"))
public class FieldSettings extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** Cash an officer may hold before handing over (FR-FLD-04). */
    @Column(name = "cash_in_hand_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal cashInHandLimit = new BigDecimal("1000000");
    /** Offline data on the device expires after this many hours without a sync. */
    @Column(name = "offline_expiry_hours", nullable = false)
    private int offlineExpiryHours = 72;
    /** Many collections at one point: this many different customers within the radius on a day. */
    @Column(name = "cluster_collections", nullable = false)
    private int clusterCollections = 5;
    @Column(name = "cluster_radius_meters", nullable = false)
    private int clusterRadiusMeters = 30;
    /** A collection this far from where the customer was first visited is flagged. */
    @Column(name = "far_from_client_meters", nullable = false)
    private int farFromClientMeters = 3000;
}
