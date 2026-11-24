package tz.com.microfinace.payments.entities;

import tz.com.microfinace.keySecrets.services.Sealing;
import tz.com.microfinace.keySecrets.services.PersonalDataHolder;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A customer payment collected through payment-service (BP-35 inbound: USSD push, control number or checkout link).
 * The reference is ours and unique; payment-service retries it as new attempts and reports each final result.
 */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "payment_collections",
        uniqueConstraints = @UniqueConstraint(name = "uq_payment_collections_reference", columnNames = "reference"),
        indexes = @Index(name = "idx_payment_collections_status", columnList = "tenant_id, status"))
public class PaymentCollection extends BaseEntity<UUID> implements PersonalDataHolder {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** Sent to payment-service as reference; unique across institutions. */
    @Column(nullable = false, length = 40)
    private String reference;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CollectionPurpose purpose;
    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false)
    private TargetType targetType;
    @Column(name = "target_id", nullable = false)
    private UUID targetId;
    /** Loan number or savings account number. */
    @Column(name = "target_ref", nullable = false, length = 40)
    private String targetRef;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    /** CLICKPESA or SELCOM. */
    @Column(nullable = false, length = 20)
    private String provider;
    /** MOBILE_MONEY, BILLPAY or CHECKOUT. */
    @Column(nullable = false, length = 20)
    private String method;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "phone", length = 30)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyPhone;
    @Column(name = "phone_enc", length = 300)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String phoneEnc;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CollectionStatus status;
    /** payment-service's status of the latest attempt (CREATED, PROCESSING, PENDING, SUCCESS ...). */
    @Column(name = "remote_status", length = 20)
    private String remoteStatus;
    @Column
    private Integer attempt;
    /** payment-service's reference sent to the provider (PAY…); quote it to support. */
    @Column(name = "payment_reference", length = 40)
    private String paymentReference;
    @Column(name = "control_number", length = 40)
    private String controlNumber;
    @Column(name = "payment_url", length = 500)
    private String paymentUrl;
    /** The provider's transaction id and wallet (e.g. AIRTEL-MONEY) of the successful payment. */
    @Column(name = "transaction_id", length = 100)
    private String transactionId;
    @Column(length = 40)
    private String channel;
    /** What was actually collected (may differ from the amount asked for). */
    @Column(name = "paid_amount", precision = 19, scale = 2)
    private BigDecimal paidAmount;
    @Column(name = "paid_at")
    private LocalDateTime paidAt;
    @Column(length = 500)
    private String message;
    /** The loan or savings transaction that took the money. */
    @Column(name = "posting_id")
    private UUID postingId;
    @Column(name = "suspense_journal_id")
    private UUID suspenseJournalId;
    @Column(name = "resolved_by")
    private UUID resolvedBy;
    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;
    @Version
    private Long version;

    // ---------------------------------------------------------------- encrypted personal data (BP-52)

    public String getPhone() {
        return phoneEnc != null ? Sealing.open("payments.phone", phoneEnc) : legacyPhone;
    }

    public void setPhone(String value) {
        phoneEnc = Sealing.seal(tenantId, "payments.phone", value);
        legacyPhone = phoneEnc == null ? value : null;
    }

    @Override
    public boolean hasPlaintextPersonalData() {
        return legacyPhone != null;
    }

    @Override
    public void encryptPersonalData() {
        setPhone(getPhone());
    }
}
