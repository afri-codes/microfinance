package tz.com.microfinace.loans.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A field verification visit for a loan application (BP-17 step 8): home and business visited, geo-tagged, photographed,
 * assets and references confirmed, with the officer's findings and outcome.
 */
@Entity
@Table(name = "loan_field_verifications", indexes = @Index(name = "ix_field_verifications_application", columnList = "tenant_id, application_id"))
@Getter
@Setter
@NoArgsConstructor
public class FieldVerification extends BaseEntity<UUID> {
    public enum Outcome { VERIFIED, FAILED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "application_id", nullable = false)
    private UUID applicationId;
    @Column(name = "visited_on", nullable = false)
    private LocalDate visitedOn;
    @Column(name = "visited_by", nullable = false)
    private UUID visitedBy;
    /** GPS of home and business as "latitude,longitude", encrypted with the institution's data key (BP-52). */
    @Column(name = "home_position_enc", length = 300)
    @lombok.Getter(lombok.AccessLevel.NONE) @lombok.Setter(lombok.AccessLevel.NONE)
    private String homePositionEnc;
    @Column(name = "business_position_enc", length = 300)
    @lombok.Getter(lombok.AccessLevel.NONE) @lombok.Setter(lombok.AccessLevel.NONE)
    private String businessPositionEnc;
    /** Photos and the signed visit form (comma-separated upload ids). */
    @Column(name = "file_ids", nullable = false, length = 2000)
    private String fileIds;
    @Column(name = "assets_confirmed", nullable = false)
    private Boolean assetsConfirmed;
    @Column(name = "references_confirmed", nullable = false)
    private Boolean referencesConfirmed;
    @Column(nullable = false, length = 2000)
    private String findings;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Outcome outcome;

    public void setHome(BigDecimal latitude, BigDecimal longitude) {
        homePositionEnc = seal("home", latitude, longitude);
    }

    public void setBusiness(BigDecimal latitude, BigDecimal longitude) {
        businessPositionEnc = seal("business", latitude, longitude);
    }

    public BigDecimal getHomeLatitude() {
        return open("home", homePositionEnc, 0);
    }

    public BigDecimal getHomeLongitude() {
        return open("home", homePositionEnc, 1);
    }

    public BigDecimal getBusinessLatitude() {
        return open("business", businessPositionEnc, 0);
    }

    public BigDecimal getBusinessLongitude() {
        return open("business", businessPositionEnc, 1);
    }

    private String seal(String which, BigDecimal lat, BigDecimal lng) {
        if (lat == null || lng == null) return null;
        String v = lat.toPlainString() + "," + lng.toPlainString();
        tz.com.microfinace.keySecrets.services.FieldCrypto c = tz.com.microfinace.keySecrets.services.FieldCrypto.get();
        return c == null ? "plain:" + v : c.encrypt(tenantId, "fieldVerification." + which, v); // plain only without encryption (unit tests)
    }

    private BigDecimal open(String which, String stored, int part) {
        if (stored == null) return null;
        String v;
        if (stored.startsWith("plain:")) v = stored.substring(6);
        else {
            tz.com.microfinace.keySecrets.services.FieldCrypto c = tz.com.microfinace.keySecrets.services.FieldCrypto.get();
            if (c == null) throw new IllegalStateException("Field encryption is not available to read the visit position");
            v = c.decrypt(tenantId, "fieldVerification." + which, stored);
        }
        return new BigDecimal(v.split(",")[part]);
    }
}
