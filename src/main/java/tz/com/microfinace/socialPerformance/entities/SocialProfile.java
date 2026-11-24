package tz.com.microfinace.socialPerformance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A client's social data at onboarding or a renewal (BP-66): the poverty probability index score and the likelihood of
 * living below the poverty line from the institution's PPI lookup table, location, first-time borrower, business type.
 * Gender and youth are taken from the customer record as at the capture date.
 */
@Entity
@Table(name = "sp_profiles", indexes = @Index(name = "ix_sp_profiles", columnList = "tenant_id, customer_id, captured_on"))
@Getter
@Setter
@NoArgsConstructor
public class SocialProfile extends BaseEntity<UUID> {
    public enum Stage { ONBOARDING, RENEWAL }

    public enum Location { RURAL, PERI_URBAN, URBAN }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Stage stage;
    @Column(name = "captured_on", nullable = false)
    private LocalDate capturedOn;
    @Column(name = "ppi_score")
    private Integer ppiScore;
    @Column(name = "ppi_version", length = 60)
    private String ppiVersion;
    /** Percent likely to live below the table's poverty line. */
    @Column(name = "poverty_likelihood", precision = 6, scale = 2)
    private BigDecimal povertyLikelihood;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Location location;
    @Column(name = "first_time_borrower", nullable = false)
    private boolean firstTimeBorrower;
    @Column(name = "business_type", length = 60)
    private String businessType;
    @Column(name = "household_size")
    private Integer householdSize;
    @Column(length = 10)
    private String gender;
    @Column(nullable = false)
    private boolean youth;
}
