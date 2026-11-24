package tz.com.microfinace.savings.dto;

import tz.com.microfinace.product.entities.ProductCategory;
import tz.com.microfinace.savings.entities.*;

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
public class SavingsAccountResponse {
    private UUID id;
    private String accountNo;
    private UUID customerId;
    private UUID productId;
    private UUID productVersionId;
    private String productName;
    private ProductCategory category;
    private UUID branchId;
    private String currency;
    private SavingsAccountStatus status;
    private BigDecimal ledgerBalance;
    /** Ledger balance less holds, liens, minimum balance and withdrawals waiting for approval (FR-SAV-03); 0 when frozen. */
    private BigDecimal availableBalance;
    private BigDecimal heldAmount;
    private boolean frozen;
    /** Interest earned, not yet credited (rounded). */
    private BigDecimal accruedInterest;
    private Mandate mandate;
    private String nomineeName;
    private String nomineePhone;
    private String nomineeRelationship;
    private LocalDate openedOn;
    private Integer termMonths;
    private LocalDate maturityDate;
    private MaturityInstruction maturityInstruction;
    private LocalDate lastCustomerActivityOn;
    private LocalDate dormantSince;
    private boolean reactivationRequested;
    private LocalDate closedOn;
    private String closeReason;
    /** Filled on the single-account view. */
    private List<HoldResponse> holds;
}
