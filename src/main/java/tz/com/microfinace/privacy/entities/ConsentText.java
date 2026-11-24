package tz.com.microfinace.privacy.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.util.UUID;

/**
 * The wording a customer agrees to, per purpose and language, versioned (DB consent_texts). A material change makes
 * consents given to older versions due for renewal.
 */
@Entity
@Table(name = "consent_texts", uniqueConstraints = @UniqueConstraint(name = "uq_consent_texts_version", columnNames = {"purpose_id", "language", "version_no"}))
@Getter
@Setter
@NoArgsConstructor
public class ConsentText extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "purpose_id", nullable = false)
    private UUID purposeId;
    @Column(nullable = false, length = 5)
    private String language;
    @Column(name = "version_no", nullable = false)
    private int versionNo;
    @Column(nullable = false, length = 2000)
    private String text;
    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;
    /** A material change: consents to earlier versions must be asked again. */
    @Column(nullable = false)
    private boolean material;
}
