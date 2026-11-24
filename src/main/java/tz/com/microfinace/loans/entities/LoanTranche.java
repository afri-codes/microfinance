package tz.com.microfinace.loans.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A later payout of a loan approved for more than its first tranche (BP-22): requested with the condition it met
 * (construction stage reached, inventory delivered), paid on a second person's approval, and spread over the
 * instalments not yet due.
 */
@Entity
@Table(name = "loan_tranches", indexes = @Index(name = "ix_loan_tranches_loan", columnList = "loan_id"))
@Getter
@Setter
@NoArgsConstructor
public class LoanTranche extends BaseEntity<UUID> {
    public enum Status { REQUESTED, DISBURSED, REJECTED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "loan_id", nullable = false)
    private UUID loanId;
    @Column(nullable = false)
    private Integer number;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Channel channel;
    @Column(length = 100)
    private String reference;
    /** What was checked before this tranche, e.g. "Roof stage inspected 12 Nov". */
    @Column(name = "condition_met", nullable = false, length = 500)
    private String conditionMet;
    @Column(name = "evidence_file_id")
    private UUID evidenceFileId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.REQUESTED;
    @Column(name = "requested_by", nullable = false)
    private UUID requestedBy;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "disbursed_on")
    private LocalDate disbursedOn;
    @Column(name = "transaction_id")
    private UUID transactionId;
    @Column(length = 300)
    private String comment;
}
