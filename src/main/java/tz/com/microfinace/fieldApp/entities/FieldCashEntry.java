package tz.com.microfinace.fieldApp.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * The cash an officer holds (BP-31 steps 5 to 8), account 1160: collections in, handovers and approved shortages
 * out. Each collection keeps its receipt, place and time for the fraud checks.
 */
@Getter
@Setter
@Entity
@Table(name = "field_cash_entries", indexes = {@Index(name = "ix_field_cash_officer", columnList = "tenant_id, officer_id"),
        @Index(name = "ix_field_cash_receipt", columnList = "tenant_id, receipt_no")})
public class FieldCashEntry extends BaseEntity<UUID> {
    public enum Kind { LOAN_COLLECTION, SAVINGS_COLLECTION, DISPUTED_COLLECTION, HANDOVER, SHORTAGE, REFUND }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "officer_id", nullable = false)
    private UUID officerId;
    @Column(name = "branch_id")
    private UUID branchId;
    @Column(nullable = false, length = 3)
    private String currency;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 25)
    private Kind kind;
    /** Positive in the officer's hand, negative out of it. */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(name = "customer_id")
    private UUID customerId;
    @Column(name = "receipt_no", length = 30)
    private String receiptNo;
    @Column(name = "device_id", length = 100)
    private String deviceId;
    @Column(name = "occurred_at")
    private LocalDateTime occurredAt;
    @Column(precision = 10, scale = 7)
    private BigDecimal latitude;
    @Column(precision = 10, scale = 7)
    private BigDecimal longitude;
    @Column(name = "reference", length = 100)
    private String reference;
    @Column(name = "handover_id")
    private UUID handoverId;
}
