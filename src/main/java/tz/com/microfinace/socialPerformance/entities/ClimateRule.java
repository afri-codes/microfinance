package tz.com.microfinace.socialPerformance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/**
 * A tagging rule (BP-66): a sector keyword in the loan purpose or the client's business type ("solar", "irrigation"
 * are green; "rain-fed maize" exposed), or a region (a drought- or flood-prone branch region) and what it means.
 */
@Entity
@Table(name = "sp_climate_rules")
@Getter
@Setter
@NoArgsConstructor
public class ClimateRule extends BaseEntity<UUID> {
    public enum Kind { SECTOR, REGION }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Kind kind;
    /** A keyword (case-insensitive) or a region name. */
    @Column(nullable = false, length = 100)
    private String match;
    @Column(nullable = false)
    private boolean green;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ClimateTag.Exposure exposure = ClimateTag.Exposure.NONE;
    @Column(nullable = false, length = 300)
    private String reason;
    @Column(nullable = false)
    private boolean active = true;
}
