package tz.com.microfinace.delinquency.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** A promise to pay (DB promises_to_pay): kept if the amount is paid by the date plus grace, otherwise broken and escalated. */
@Entity
@Table(name = "promises_to_pay", indexes = @Index(name = "ix_promises_case", columnList = "case_id, status"))
@Getter
@Setter
@NoArgsConstructor
public class PromiseToPay extends BaseEntity<UUID> {
    public enum Status { OPEN, KEPT, BROKEN, REPLACED }

    @Column(name = "case_id", nullable = false)
    private UUID caseId;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(name = "promise_date", nullable = false)
    private LocalDate promiseDate;
    @Column(name = "made_at", nullable = false)
    private LocalDateTime madeAt;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.OPEN;
    @Column(name = "paid_amount", precision = 19, scale = 2)
    private BigDecimal paidAmount;
    @Column(name = "settled_on")
    private LocalDate settledOn;
}
