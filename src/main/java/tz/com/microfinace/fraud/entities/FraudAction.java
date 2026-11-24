package tz.com.microfinace.fraud.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * What was done about a case (BP-39): freeze payouts, block (blacklist) a customer's ID and phone, reverse or recover
 * money (done in the module that owns it, referenced here), refer to HR or legal.
 */
@Entity
@Table(name = "fraud_actions", indexes = @Index(name = "ix_fraud_actions_case", columnList = "case_id"))
@Getter
@Setter
@NoArgsConstructor
public class FraudAction extends BaseEntity<UUID> {
    public enum Kind { FREEZE_DISBURSEMENTS, LIFT_FREEZE, BLOCK_CUSTOMER, REVERSE, RECOVER, HR_LEGAL }

    @Column(name = "case_id", nullable = false)
    private UUID caseId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Kind kind;
    @Column(name = "subject_id")
    private UUID subjectId;
    @Column(precision = 19, scale = 4)
    private BigDecimal amount;
    @Column(length = 100)
    private String reference;
    @Column(nullable = false, length = 1000)
    private String note;
}
