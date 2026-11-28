package tz.com.microfinace.delinquency.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** Offsetting the borrower's savings against the arrears (BP-28 step 6): requested, then approved by someone else, with notice. */
@Entity
@Table(name = "collection_offsets", indexes = @Index(name = "ix_collection_offsets_case", columnList = "case_id"))
@Getter
@Setter
@NoArgsConstructor
public class SavingsOffset extends BaseEntity<UUID> {
    public enum Status { PENDING, POSTED, REJECTED }

    @Column(name = "case_id", nullable = false)
    private UUID caseId;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "savings_account_id", nullable = false)
    private UUID savingsAccountId;
    /** Set when the savings are a guarantor's, invoked for the borrower's arrears (BP-28 step 5); the borrower's own otherwise. */
    @Column(name = "guarantor_customer_id")
    private UUID guarantorCustomerId;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 500)
    private String reason;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PENDING;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "savings_transaction_id")
    private UUID savingsTransactionId;
    @Column(name = "loan_transaction_id")
    private UUID loanTransactionId;
    @Column(name = "decision_comment", length = 500)
    private String decisionComment;
}
