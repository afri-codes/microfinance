package tz.com.microfinace.valueChain.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** Inputs delivered to one farmer against a delivery note (BP-70): recorded by one person, confirmed by another; the loan pays for it. */
@Entity
@Table(name = "vc_deliveries", uniqueConstraints = @UniqueConstraint(name = "uq_vc_deliveries_note", columnNames = {"tenant_id", "delivery_note_no"}),
        indexes = @Index(name = "ix_vc_deliveries_agreement", columnList = "agreement_id"))
@Getter
@Setter
@NoArgsConstructor
public class VcDelivery extends BaseEntity<UUID> {
    public enum Status { RECORDED, CONFIRMED, PAID }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "agreement_id", nullable = false)
    private UUID agreementId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "application_id", nullable = false)
    private UUID applicationId;
    @Column(name = "delivery_note_no", nullable = false, length = 60)
    private String deliveryNoteNo;
    @Column(nullable = false, length = 500)
    private String items;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal value;
    @Column(name = "delivered_on", nullable = false)
    private LocalDate deliveredOn;
    @Column(name = "file_id")
    private UUID fileId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.RECORDED;
    @Column(name = "confirmed_by")
    private UUID confirmedBy;
    @Column(name = "confirmed_at")
    private LocalDateTime confirmedAt;
    @Column(name = "supplier_payment_id")
    private UUID supplierPaymentId;
}
