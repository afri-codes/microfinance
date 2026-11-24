package tz.com.microfinace.insurance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** Premiums paid over to an insurer (BP-45): prepared by one person, paid by another (Dr premiums payable; Cr bank). */
@Entity
@Table(name = "premium_remittances")
@Getter
@Setter
@NoArgsConstructor
public class PremiumRemittance extends BaseEntity<UUID> {
    public enum Status { PREPARED, PAID }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "insurer_id", nullable = false)
    private UUID insurerId;
    @Column(name = "remittance_no", nullable = false, length = 30)
    private String remittanceNo;
    @Column(nullable = false)
    private int policies;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 3)
    private String currency;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PREPARED;
    @Column(name = "prepared_by", nullable = false)
    private UUID preparedBy;
    @Column(name = "paid_by")
    private UUID paidBy;
    @Column(name = "paid_at")
    private LocalDateTime paidAt;
    @Column(name = "bank_reference", length = 100)
    private String bankReference;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
}
