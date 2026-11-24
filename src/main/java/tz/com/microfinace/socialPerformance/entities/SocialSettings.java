package tz.com.microfinace.socialPerformance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/**
 * Social reporting settings (BP-66): the youth age limit, and the codes the institution's investors and the Cerise+SPTF
 * SPI tool use for each metric ({"womenPercent":"<code>",...}), entered by the institution from those frameworks.
 */
@Entity
@Table(name = "sp_settings", uniqueConstraints = @UniqueConstraint(name = "uq_sp_settings", columnNames = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class SocialSettings extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** Youth: younger than this (the African Youth Charter counts 15 to 35). */
    @Column(name = "youth_age_limit", nullable = false)
    private int youthAgeLimit = 35;
    @Column(name = "indicator_codes", columnDefinition = "text")
    private String indicatorCodes;
}
