package tz.com.microfinace.fieldApp.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** A geo-tagged visit to a customer or group (BP-31 step 3). */
@Getter
@Setter
@Entity
@Table(name = "field_visits", indexes = {@Index(name = "ix_field_visits_officer", columnList = "tenant_id, officer_id, check_in_at"),
        @Index(name = "ix_field_visits_customer", columnList = "tenant_id, customer_id")})
public class FieldVisit extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "officer_id", nullable = false)
    private UUID officerId;
    @Column(name = "device_id", length = 100)
    private String deviceId;
    @Column(name = "client_id", length = 100)
    private String clientId;
    @Column(name = "customer_id")
    private UUID customerId;
    @Column(name = "group_id")
    private UUID groupId;
    @Column(name = "check_in_at", nullable = false)
    private LocalDateTime checkInAt;
    @Column(name = "in_lat", precision = 10, scale = 7)
    private BigDecimal inLat;
    @Column(name = "in_lon", precision = 10, scale = 7)
    private BigDecimal inLon;
    @Column(name = "check_out_at")
    private LocalDateTime checkOutAt;
    @Column(name = "out_lat", precision = 10, scale = 7)
    private BigDecimal outLat;
    @Column(name = "out_lon", precision = 10, scale = 7)
    private BigDecimal outLon;
    @Column(length = 40)
    private String outcome;
    @Column(length = 2000)
    private String notes;
    /** Uploaded photos, comma-separated file ids. */
    @Column(name = "photo_file_ids", length = 1000)
    private String photoFileIds;
}
