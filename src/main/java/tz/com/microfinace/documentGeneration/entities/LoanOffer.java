package tz.com.microfinace.documentGeneration.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A loan offer letter with its key facts statement (BP-21, BP-64, FR-LON-11): what the customer was shown, as a PDF in
 * the document vault and its SHA-256, and how they signed it. The signed copy is a separate, image-based PDF whose
 * hash is recorded at signing, so any later change to either file shows.
 */
@Entity
@Table(name = "loan_offers", indexes = @Index(name = "ix_loan_offers_application", columnList = "tenant_id, application_id"))
@Getter
@Setter
@NoArgsConstructor
public class LoanOffer extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "application_id", nullable = false)
    private UUID applicationId;
    @Column(name = "application_no", nullable = false, length = 40)
    private String applicationNo;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "offer_no", nullable = false, length = 40)
    private String offerNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OfferStatus status;
    @Column(nullable = false, length = 5)
    private String language;
    @Column(name = "expires_on", nullable = false)
    private LocalDate expiresOn;
    /** The key facts exactly as shown (JSON of KeyFacts). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "key_facts", nullable = false, columnDefinition = "jsonb")
    private String keyFacts;
    @Column(name = "offer_file_id", nullable = false)
    private UUID offerFileId;
    @Column(name = "offer_sha256", nullable = false, length = 64)
    private String offerSha256;

    // OTP signing
    @Column(name = "otp_hash", length = 64)
    private String otpHash;
    @Column(name = "otp_sent_at")
    private LocalDateTime otpSentAt;
    @Column(name = "otp_sends", nullable = false)
    private int otpSends;
    @Column(name = "otp_attempts", nullable = false)
    private int otpAttempts;
    @Column(name = "otp_phone_masked", length = 30)
    private String otpPhoneMasked;

    // Signature
    @Enumerated(EnumType.STRING)
    @Column(name = "signature_method", length = 20)
    private SignatureMethod signatureMethod;
    @Column(name = "signed_at")
    private LocalDateTime signedAt;
    /** The staff member who took the signature (assisted signing at the branch). */
    @Column(name = "signed_with")
    private UUID signedWith;
    @Column(name = "signer_ip", length = 64)
    private String signerIp;
    /** The customer confirmed they understood the key facts before signing (BP-64 step 5). */
    @Column(nullable = false)
    private boolean acknowledged;
    @Column(name = "signed_file_id")
    private UUID signedFileId;
    @Column(name = "signed_sha256", length = 64)
    private String signedSha256;
    @Column(name = "decline_reason", length = 500)
    private String declineReason;
    @Version
    private Long version;
}
