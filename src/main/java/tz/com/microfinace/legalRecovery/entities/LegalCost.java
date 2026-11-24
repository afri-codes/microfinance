package tz.com.microfinace.legalRecovery.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A cost of the case (advocate's fee, court fee, storage, auctioneer): recorded by one person and paid on another's
 * approval (Dr recoverable recovery costs; Cr bank); recovered first from the proceeds.
 */
@Entity
@Table(name = "legal_costs", indexes = @Index(name = "ix_legal_costs_case", columnList = "case_id"))
@Getter
@Setter
@NoArgsConstructor
public class LegalCost extends BaseEntity<UUID> {
    public enum Status { RECORDED, PAID, REJECTED }

    @Column(name = "case_id", nullable = false)
    private UUID caseId;
    @Column(nullable = false, length = 300)
    private String description;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(name = "invoice_file_id")
    private UUID invoiceFileId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.RECORDED;
    @Column(name = "recorded_by", nullable = false)
    private UUID recordedBy;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "bank_reference", length = 100)
    private String bankReference;
}
