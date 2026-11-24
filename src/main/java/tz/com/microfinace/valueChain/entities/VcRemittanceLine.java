package tz.com.microfinace.valueChain.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** One farmer's line of a remittance file: what was deducted, what it paid on the loan, what is left over or short. */
@Entity
@Table(name = "vc_remittance_lines", indexes = @Index(name = "ix_vc_remittance_lines", columnList = "remittance_id"))
@Getter
@Setter
@NoArgsConstructor
public class VcRemittanceLine extends BaseEntity<UUID> {
    public enum Status { MATCHED, UNMATCHED, APPLIED, SHORTFALL, OVERPAID, FAILED }

    @Column(name = "remittance_id", nullable = false)
    private UUID remittanceId;
    @Column(name = "line_no", nullable = false)
    private int lineNo;
    @Column(name = "customer_no", nullable = false, length = 30)
    private String customerNo;
    @Column(name = "customer_id")
    private UUID customerId;
    @Column(name = "loan_id")
    private UUID loanId;
    @Column(name = "gross_sale", precision = 19, scale = 2)
    private BigDecimal grossSale;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal deduction;
    @Column(name = "outstanding_before", precision = 19, scale = 2)
    private BigDecimal outstandingBefore;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal applied = BigDecimal.ZERO;
    /** Paid in beyond what the farmer owed: held in suspense for refund. */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal excess = BigDecimal.ZERO;
    /** Still owed after this deduction (harvest passed): for the group guarantee and collections. */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal shortfall = BigDecimal.ZERO;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;
    @Column(length = 300)
    private String note;
}
