package tz.com.microfinace.privacy.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One grant, refusal or withdrawal (DB consents; append-only history, BP-48): the text version shown, the channel and
 * the evidence. The latest record of a customer and purpose is the current state.
 */
@Entity
@Table(name = "consents", indexes = @Index(name = "ix_consents_subject", columnList = "tenant_id, customer_id, purpose_code"))
@Getter
@Setter
@NoArgsConstructor
public class ConsentRecord extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "purpose_id", nullable = false)
    private UUID purposeId;
    @Column(name = "purpose_code", nullable = false, length = 40)
    private String purposeCode;
    @Column(name = "text_id")
    private UUID textId;
    @Column(name = "text_version")
    private Integer textVersion;
    @Column(length = 5)
    private String language;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ConsentStatus status;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ConsentChannel channel;
    /** Signature file, OTP reference or voice log id. */
    @Column(name = "evidence_ref", length = 200)
    private String evidenceRef;
    @Column(name = "expires_at")
    private LocalDateTime expiresAt;
}
