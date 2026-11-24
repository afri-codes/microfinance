package tz.com.microfinace.kyc.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** A possible match between a customer and a watchlist entry (BP-08 step 4). Kept with the list version used;
 * POTENTIAL hits block KYC approval until compliance resolves them. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "screening_results", uniqueConstraints = @UniqueConstraint(name = "uq_screening_customer_entry", columnNames = {"customer_id", "watchlist_entry_id"}),
        indexes = @Index(name = "idx_screening_results_tenant_status", columnList = "tenant_id, status"))
public class ScreeningResult extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "watchlist_entry_id", nullable = false)
    private UUID watchlistEntryId;
    @Column(name = "list_name", nullable = false, length = 60)
    private String listName;
    @Column(name = "list_version", nullable = false, length = 40)
    private String listVersion;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ListCategory category;
    @Column(name = "matched_name", nullable = false, length = 300)
    private String matchedName;
    /** 1.0 for an exact ID number match, otherwise name similarity. */
    @Column(name = "match_score", precision = 5, scale = 4, nullable = false)
    private BigDecimal matchScore;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ScreeningStatus status;
    @Column(name = "reviewed_by")
    private UUID reviewedBy;
    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;
    @Column(name = "review_note", length = 500)
    private String reviewNote;
}
