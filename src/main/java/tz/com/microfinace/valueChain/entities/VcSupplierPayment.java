package tz.com.microfinace.valueChain.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** A payment to the input supplier for delivered, financed inputs (BP-70): prepared by one person, approved and paid by another. */
@Entity
@Table(name = "vc_supplier_payments", indexes = @Index(name = "ix_vc_supplier_payments", columnList = "agreement_id"))
@Getter
@Setter
@NoArgsConstructor
public class VcSupplierPayment extends BaseEntity<UUID> {
    public enum Status { PREPARED, PAID }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "agreement_id", nullable = false)
    private UUID agreementId;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(name = "delivery_value", nullable = false, precision = 19, scale = 2)
    private BigDecimal deliveryValue;
    @Column(nullable = false)
    private int deliveries;
    @Column(name = "delivery_ids", nullable = false, columnDefinition = "text")
    private String deliveryIds;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PREPARED;
    @Column(name = "prepared_by", nullable = false)
    private UUID preparedBy;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "paid_at")
    private LocalDateTime paidAt;
    @Column(name = "bank_reference", length = 100)
    private String bankReference;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
}
