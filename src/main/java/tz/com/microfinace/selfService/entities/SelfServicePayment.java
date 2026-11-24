package tz.com.microfinace.selfService.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** A payment a customer started from the app or USSD (FR-CHN-02): one collection per idempotency key. */
@Getter
@Setter
@Entity
@Table(name = "self_service_payments", uniqueConstraints = @UniqueConstraint(name = "uq_self_service_payment_key", columnNames = {"tenant_id", "idempotency_key"}))
public class SelfServicePayment extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "idempotency_key", nullable = false, length = 100)
    private String idempotencyKey;
    @Column(name = "collection_id", nullable = false)
    private UUID collectionId;
    @Column(nullable = false, length = 10)
    private String channel;
}
