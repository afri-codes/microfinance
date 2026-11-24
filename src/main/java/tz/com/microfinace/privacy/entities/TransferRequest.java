package tz.com.microfinace.privacy.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * An entry of the cross-border transfer register (BP-51, FR-CMP-10, DB transfer_register): data, recipient, country,
 * purpose and legal basis; the DPO's approval with conditions, permit reference and expiry.
 */
@Entity
@Table(name = "transfer_register", indexes = @Index(name = "ix_transfer_register_recipient", columnList = "tenant_id, recipient_code, status"))
@Getter
@Setter
@NoArgsConstructor
public class TransferRequest extends BaseEntity<UUID> {
    public enum Status { REQUESTED, APPROVED, REJECTED, REVOKED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "request_no", nullable = false, length = 30)
    private String requestNo;
    /** The integration's code, as the gate is called with (e.g. a cloud SMS provider). */
    @Column(name = "recipient_code", nullable = false, length = 60)
    private String recipientCode;
    @Column(name = "recipient_name", nullable = false, length = 200)
    private String recipientName;
    @Column(name = "country_code", nullable = false, length = 2)
    private String countryCode;
    @Column(name = "data_categories", nullable = false, length = 500)
    private String dataCategories;
    @Column(nullable = false, length = 500)
    private String purpose;
    @Column(length = 100)
    private String frequency;
    @Column(name = "legal_basis", length = 300)
    private String legalBasis;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;
    @Column(name = "permit_ref", length = 100)
    private String permitRef;
    @Column(length = 1000)
    private String conditions;
    @Column(name = "expires_on")
    private LocalDate expiresOn;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "transfers_logged", nullable = false)
    private long transfersLogged;
    @Column(name = "last_transfer_at")
    private LocalDateTime lastTransferAt;
}
