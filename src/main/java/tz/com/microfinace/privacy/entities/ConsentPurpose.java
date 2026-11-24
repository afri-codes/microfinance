package tz.com.microfinace.privacy.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** A purpose personal data is used for (BP-48, DB consent_purposes), e.g. MARKETING or CREDIT_BUREAU. */
@Entity
@Table(name = "consent_purposes", uniqueConstraints = @UniqueConstraint(name = "uq_consent_purposes_code", columnNames = {"tenant_id", "code"}))
@Getter
@Setter
@NoArgsConstructor
public class ConsentPurpose extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false, length = 40)
    private String code;
    @Column(nullable = false, length = 150)
    private String name;
    @Column(length = 500)
    private String description;
    @Enumerated(EnumType.STRING)
    @Column(name = "legal_basis", nullable = false, length = 30)
    private LegalBasis legalBasis;
    /** Consent lapses after this many days and must be asked again; null = no expiry. */
    @Column(name = "default_expiry_days")
    private Integer defaultExpiryDays;
    @Column(nullable = false)
    private boolean active = true;
}
