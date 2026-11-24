package tz.com.microfinace.payment.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * An outbound payment on a rail (BP-58): the payee and its confirmation (MATCH, CLOSE_MATCH, NO_MATCH), the override
 * by an officer and a checker when needed, the pacs.008 sent and the pacs.002 status, then settlement or rejection
 * with the ISO reason code.
 */
@Getter
@Setter
@Entity
@Table(name = "payment_orders", uniqueConstraints = {@UniqueConstraint(name = "uq_payment_order_no", columnNames = {"tenant_id", "order_no"}),
        @UniqueConstraint(name = "uq_payment_order_e2e", columnNames = {"tenant_id", "end_to_end_id"})})
public class PaymentOrder extends BaseEntity<UUID> {
    public enum Status { PAYEE_MISMATCH, HELD_FOR_CONFIRMATION, OVERRIDE_PENDING, READY, SENT, SEND_FAILED, SETTLED, REJECTED, CANCELLED }

    public enum Match { MATCH, CLOSE_MATCH, NO_MATCH, UNAVAILABLE }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "order_no", nullable = false, length = 30)
    private String orderNo;
    @Column(nullable = false, length = 30)
    private String purpose;
    /** The loan application paid out. */
    @Column(name = "application_id")
    private UUID applicationId;
    @Column(name = "loan_id")
    private UUID loanId;
    @Column(name = "loan_no", length = 30)
    private String loanNo;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "branch_id")
    private UUID branchId;
    /** The name on the institution's record of the customer. */
    @Column(name = "expected_name", nullable = false, length = 140)
    private String expectedName;
    @Column(name = "payee_account", nullable = false, length = 40)
    private String payeeAccount;
    /** The payee's bank (BIC or scheme member code). */
    @Column(name = "payee_agent", nullable = false, length = 20)
    private String payeeAgent;
    @Column(name = "payee_town", length = 35)
    private String payeeTown;
    @Column(name = "payee_country", length = 2)
    private String payeeCountry;
    @Enumerated(EnumType.STRING)
    @Column(name = "match_result", length = 15)
    private Match matchResult;
    @Column(name = "returned_name", length = 140)
    private String returnedName;
    @Column(name = "match_score", precision = 4, scale = 3)
    private BigDecimal matchScore;
    @Column(name = "checked_at")
    private LocalDateTime checkedAt;
    @Column(name = "override_reason", length = 500)
    private String overrideReason;
    @Column(name = "override_by")
    private UUID overrideBy;
    @Column(name = "override_approved_by")
    private UUID overrideApprovedBy;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 25)
    private Status status;
    @Column(precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(length = 3)
    private String currency;
    @Column(name = "msg_id", length = 35)
    private String msgId;
    @Column(name = "end_to_end_id", length = 35)
    private String endToEndId;
    @Column(length = 36)
    private String uetr;
    @Column(name = "pacs008", columnDefinition = "text")
    private String pacs008;
    @Column(name = "pacs002", columnDefinition = "text")
    private String pacs002;
    @Column(name = "status_reason", length = 10)
    private String statusReason;
    @Column(name = "status_detail", length = 300)
    private String statusDetail;
    @Column(name = "sent_at")
    private LocalDateTime sentAt;
    @Column(name = "settled_at")
    private LocalDateTime settledAt;
    @Column(name = "settlement_journal_id")
    private UUID settlementJournalId;
    @Column(name = "released_by")
    private UUID releasedBy;
    @Version
    private Long version;
}
