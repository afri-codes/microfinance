package tz.com.microfinace.accounting.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * What the institution's local GAAP book is built on (BP-56): IFRS (Tanzania and Kenya use full IFRS as national GAAP)
 * or the regulatory book (where the local framework provisions like the regulator), plus local-only adjustments posted
 * to LOCAL_GAAP. A change waits for a second person: it changes every local GAAP report.
 */
@Entity
@Table(name = "book_settings", uniqueConstraints = @UniqueConstraint(name = "uq_book_settings_tenant", columnNames = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class BookSettings extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Enumerated(EnumType.STRING)
    @Column(name = "local_gaap_basis", nullable = false, length = 20)
    private Book localGaapBasis = Book.IFRS;
    /** The framework's name in reports, e.g. "IFRS as adopted by NBAA" or "PCEC (BCEAO)". */
    @Column(name = "local_gaap_name", nullable = false, length = 100)
    private String localGaapName = "IFRS as adopted locally";
    @Enumerated(EnumType.STRING)
    @Column(name = "pending_basis", length = 20)
    private Book pendingBasis;
    @Column(name = "pending_name", length = 100)
    private String pendingName;
    @Column(name = "pending_reason", length = 500)
    private String pendingReason;
    @Column(name = "requested_by")
    private UUID requestedBy;
    @Column(name = "requested_at")
    private LocalDateTime requestedAt;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
}
