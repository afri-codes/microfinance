package tz.com.microfinace.remittances.entities;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import tz.com.microfinace.keySecrets.services.Sealing;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One cross-border remittance (BP-59). The originator's and beneficiary's details (FATF R.16) are kept encrypted with
 * the institution's key. Inbound: received from a partner, checked for complete data, screened, converted at the
 * approved rate and credited to a savings account or a loan; held while data is missing or a screening match is
 * reviewed, or returned. Outbound: collected from the customer's KYC record, approved by a second person, debited
 * and sent through the partner.
 */
@Entity
@Table(name = "remittances", uniqueConstraints = @UniqueConstraint(name = "uk_remittance_ref", columnNames = {"partner_id", "direction", "reference"}),
        indexes = {@Index(name = "ix_remittances_status", columnList = "tenant_id, status"), @Index(name = "ix_remittances_customer", columnList = "tenant_id, customer_id")})
@Getter
@Setter
@NoArgsConstructor
public class Remittance extends BaseEntity<UUID> {
    public enum Direction { INBOUND, OUTBOUND }

    public enum Status {
        /** Inbound: waiting for originator or beneficiary data from the sender (a request for information was sent). */
        HELD_INFORMATION,
        /** Inbound: a screening match on the originator or beneficiary is with compliance. */
        HELD_SCREENING,
        CREDITED,
        /** Inbound: sent back to the partner (data never came, or compliance refused it). */
        RETURNED,
        /** Outbound: recorded, waiting for a second person. */
        PENDING_APPROVAL,
        /** Outbound: debited and handed to the partner. */
        SENT,
        /** Outbound: the partner paid the beneficiary. */
        PAID,
        /** Outbound: the partner could not pay; the customer is refunded. */
        FAILED,
        REJECTED
    }

    public enum Instruction { SAVINGS, LOAN_REPAYMENT }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "remittance_no", nullable = false, length = 30)
    private String remittanceNo;
    @Column(name = "partner_id", nullable = false)
    private UUID partnerId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Direction direction;
    /** The partner's own reference (inbound) or ours (outbound); unique per partner and direction. */
    @Column(nullable = false, length = 100)
    private String reference;
    @Column(length = 36)
    private String uetr;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(length = 200)
    private String purpose;
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private Instruction instruction;
    /** The savings account or loan credited (inbound) or debited (outbound). */
    @Column(name = "target_id")
    private UUID targetId;
    @Column(name = "customer_id")
    private UUID customerId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;
    /** Payment transparency (R.16): complete, and what is missing when not. */
    @Column(name = "r16_complete", nullable = false)
    private boolean r16Complete;
    @Column(name = "missing_data", length = 500)
    private String missingData;
    /** Hits on the sanctions, PEP and blacklist entries, or a beneficiary-name mismatch, for compliance. */
    @Column(name = "screening_notes", length = 1000)
    private String screeningNotes;
    /** The sender kept leaving data out: raised to compliance. */
    @Column(nullable = false)
    private boolean escalated;
    @Column(name = "information_requests", nullable = false)
    private int informationRequests;
    @Column(name = "fx_rate", precision = 19, scale = 8)
    private BigDecimal fxRate;
    /** In the account's or loan's currency (inbound), or what the customer paid including the fee (outbound). */
    @Column(name = "settled_amount", precision = 19, scale = 2)
    private BigDecimal settledAmount;
    @Column(name = "settled_currency", length = 3)
    private String settledCurrency;
    @Column(precision = 19, scale = 2)
    private BigDecimal fee;
    @Column(name = "transaction_id")
    private UUID transactionId;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "decision_reason", length = 500)
    private String decisionReason;

    /** R.16 data as JSON: encrypted when field encryption is on, plaintext otherwise. */
    @Column(name = "originator_enc", columnDefinition = "text")
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String originatorEnc;
    @Column(name = "beneficiary_enc", columnDefinition = "text")
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String beneficiaryEnc;
    @Column(name = "originator_plain", columnDefinition = "text")
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String originatorPlain;
    @Column(name = "beneficiary_plain", columnDefinition = "text")
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String beneficiaryPlain;

    @JsonIgnore
    public String getOriginatorJson() {
        return originatorEnc != null ? Sealing.open("remittances.originator", originatorEnc) : originatorPlain;
    }

    @JsonIgnore
    public String getBeneficiaryJson() {
        return beneficiaryEnc != null ? Sealing.open("remittances.beneficiary", beneficiaryEnc) : beneficiaryPlain;
    }

    public void setParties(String originatorJson, String beneficiaryJson) {
        originatorEnc = Sealing.seal(tenantId, "remittances.originator", originatorJson);
        originatorPlain = originatorEnc == null ? originatorJson : null;
        beneficiaryEnc = Sealing.seal(tenantId, "remittances.beneficiary", beneficiaryJson);
        beneficiaryPlain = beneficiaryEnc == null ? beneficiaryJson : null;
    }
}
