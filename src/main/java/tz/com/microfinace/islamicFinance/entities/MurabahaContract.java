package tz.com.microfinace.islamicFinance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A Murabaha (BP-67): the customer asks for an asset; the institution gets a quotation, takes the customer's promise to
 * buy (wa'd), buys the asset and owns it, then sells it to the customer at cost plus a disclosed profit fixed here,
 * paid in instalments through the loan engine (the loan's principal is the cost, its "interest" the fixed profit).
 */
@Entity
@Table(name = "murabaha_contracts", uniqueConstraints = @UniqueConstraint(name = "uk_murabaha_contract_no", columnNames = {"tenant_id", "contract_no"}),
        indexes = @Index(name = "ix_murabaha_application", columnList = "tenant_id, application_id"))
@Getter
@Setter
@NoArgsConstructor
public class MurabahaContract extends BaseEntity<UUID> {
    public enum Status {
        /** Quotation in; cost and profit fixed. */
        QUOTED,
        /** The customer signed the promise to purchase. */
        PROMISED,
        /** The purchase from the supplier is recorded and waits for a second person. */
        PURCHASE_PENDING,
        /** The institution owns the asset (actual or constructive possession). */
        ASSET_OWNED,
        /** Sold to the customer: the receivable is the sale price. */
        SOLD,
        /** Paid in full or otherwise closed. */
        CLOSED,
        CANCELLED
    }

    public enum Owner { SUPPLIER, INSTITUTION, CUSTOMER }

    public enum Possession { ACTUAL, CONSTRUCTIVE }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "contract_no", nullable = false, length = 30)
    private String contractNo;
    /** MURABAHA (sale), IJARA (lease ending in ownership) or MUSHARAKAH (diminishing partnership); null on contracts made before Ijara existed (Murabaha). */
    @Enumerated(EnumType.STRING)
    @Column(name = "contract_type", length = 20)
    private tz.com.microfinace.product.entities.IslamicContractType contractType;
    /** When the asset, or the institution's share, passed to the customer at the end of an Ijara or Musharakah. */
    @Column(name = "ownership_transferred_on")
    private java.time.LocalDate ownershipTransferredOn;
    @Column(name = "application_id", nullable = false)
    private UUID applicationId;
    @Column(name = "application_no", length = 40)
    private String applicationNo;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "branch_id")
    private UUID branchId;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "asset_description", nullable = false, length = 500)
    private String assetDescription;
    @Column(name = "supplier_name", nullable = false, length = 200)
    private String supplierName;
    @Column(name = "supplier_account", length = 100)
    private String supplierAccount;
    @Column(name = "quotation_ref", nullable = false, length = 100)
    private String quotationRef;
    @Column(name = "quotation_file_id", nullable = false)
    private UUID quotationFileId;
    @Column(name = "cost_price", nullable = false, precision = 19, scale = 2)
    private BigDecimal costPrice;
    /** Disclosed and fixed at signing; never re-priced for time (no interest). */
    @Column(name = "profit_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal profitAmount;
    @Column(name = "sale_price", nullable = false, precision = 19, scale = 2)
    private BigDecimal salePrice;
    @Column(nullable = false)
    private int instalments;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.QUOTED;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Owner owner = Owner.SUPPLIER;

    @Column(name = "promise_file_id")
    private UUID promiseFileId;
    @Column(name = "promise_signed_on")
    private LocalDate promiseSignedOn;

    @Column(name = "purchase_invoice_ref", length = 100)
    private String purchaseInvoiceRef;
    /** The supplier's invoice and the delivery or title document showing possession. */
    @Column(name = "purchase_file_id")
    private UUID purchaseFileId;
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private Possession possession;
    @Column(name = "purchase_recorded_by")
    private UUID purchaseRecordedBy;
    @Column(name = "purchase_approved_by")
    private UUID purchaseApprovedBy;
    @Column(name = "purchase_bank_ref", length = 100)
    private String purchaseBankRef;
    @Column(name = "purchased_on")
    private LocalDate purchasedOn;
    @Column(name = "purchase_journal_id")
    private UUID purchaseJournalId;

    @Column(name = "loan_id")
    private UUID loanId;
    @Column(name = "loan_no", length = 40)
    private String loanNo;
    @Column(name = "sold_on")
    private LocalDate soldOn;
    @Column(name = "closed_on")
    private LocalDate closedOn;
    @Column(name = "cancel_reason", length = 500)
    private String cancelReason;
}
