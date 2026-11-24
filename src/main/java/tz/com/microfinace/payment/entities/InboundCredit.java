package tz.com.microfinace.payment.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Money received on a rail (BP-58 inbound): a pacs.008 or a camt.054/053 credit, applied once by its end-to-end id,
 * routed by its payment reference to a loan or savings account as for mobile money, or held in suspense.
 */
@Getter
@Setter
@Entity
@Table(name = "inbound_credits", uniqueConstraints = @UniqueConstraint(name = "uq_inbound_credit_e2e", columnNames = {"tenant_id", "end_to_end_id"}))
public class InboundCredit extends BaseEntity<UUID> {
    public enum Status { APPLIED, SUSPENSE }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "end_to_end_id", nullable = false, length = 35)
    private String endToEndId;
    @Column(length = 36)
    private String uetr;
    @Column(nullable = false, length = 10)
    private String source;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "debtor_name", length = 140)
    private String debtorName;
    @Column(name = "debtor_account", length = 40)
    private String debtorAccount;
    @Column(length = 140)
    private String remittance;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status;
    @Column(name = "target_type", length = 10)
    private String targetType;
    @Column(name = "target_id")
    private UUID targetId;
    @Column(name = "transaction_id")
    private UUID transactionId;
    @Column(name = "journal_entry_id")
    private UUID journalEntryId;
    @Column(length = 300)
    private String note;
}
