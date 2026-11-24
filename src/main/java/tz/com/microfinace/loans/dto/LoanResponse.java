package tz.com.microfinace.loans.dto;

import tz.com.microfinace.loans.entities.CloseReason;
import tz.com.microfinace.loans.entities.LoanStatus;
import tz.com.microfinace.product.entities.InterestMethod;
import tz.com.microfinace.product.entities.RepaymentFrequency;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class LoanResponse {
    private UUID id;
    private String loanNo;
    private UUID applicationId;
    private UUID customerId;
    private UUID productId;
    private String productName;
    private UUID branchId;
    private UUID officerId;
    private String currency;
    private BigDecimal principal;
    private BigDecimal rate;
    private InterestMethod interestMethod;
    private RepaymentFrequency frequency;
    private int tenure;
    private BigDecimal apr;
    private LocalDate disbursedOn;
    private LocalDate maturityDate;
    private LoanStatus status;
    private int dpd;
    private int loanCycle;
    private BigDecimal principalOutstanding;
    private BigDecimal interestOutstanding;
    private BigDecimal feesOutstanding;
    private BigDecimal penaltiesOutstanding;
    private BigDecimal totalOutstanding;
    /** Due and unpaid today. */
    private BigDecimal overdueAmount;
    private LocalDate nextDueDate;
    private BigDecimal nextDueAmount;
    private CloseReason closeReason;
    private LocalDate closedOn;
    /** Filled on the single-loan view. */
    private List<InstalmentResponse> schedule;
    private List<LoanTransactionResponse> transactions;
    /** Restructured (BP-24): the risk class is held at the floor until cured. */
    private Boolean restructured;
    private Integer restructureCount;
    private Integer classificationFloorDpd;
    private Integer scheduleVersion;
    /** The borrower may cancel without penalty until this date (BP-65). */
    private LocalDate coolingOffUntil;
}
