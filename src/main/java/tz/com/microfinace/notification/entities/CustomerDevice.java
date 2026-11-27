package tz.com.microfinace.notification.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** A customer's phone running the customer app, with its push token (BP-42 device management, BP-44 push channel). */
@Entity
@Table(name = "customer_devices", uniqueConstraints = @UniqueConstraint(name = "uk_customer_device_token", columnNames = "push_token"),
        indexes = @Index(name = "ix_customer_device", columnList = "tenant_id, customer_id, active"))
@Getter
@Setter
@NoArgsConstructor
public class CustomerDevice extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "push_token", nullable = false, length = 500)
    private String pushToken;
    @Column(length = 20)
    private String platform;
    @Column(length = 100)
    private String model;
    @Column(nullable = false)
    private boolean active = true;
    @Column(name = "last_seen_at")
    private LocalDateTime lastSeenAt;
}
