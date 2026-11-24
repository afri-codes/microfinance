package tz.com.microfinace.socialPerformance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/**
 * The institution's poverty probability index lookup table (BP-66): score bands and the likelihood of living below a
 * poverty line, as published for its country (the PPI tables are licensed: the institution enters its own).
 */
@Entity
@Table(name = "sp_ppi_tables", uniqueConstraints = @UniqueConstraint(name = "uq_sp_ppi_tables", columnNames = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class PpiTable extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false, length = 60)
    private String version;
    @Column(name = "poverty_line", nullable = false, length = 100)
    private String povertyLine;
    /** [{"from":0,"to":4,"likelihood":92.1},...] covering 0 to 100. */
    @Column(nullable = false, columnDefinition = "text")
    private String bands;
}
