package tz.com.microfinace.customer.entities;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Residence, business or postal address, with GPS where captured (FR-CUS-04). The street line and the GPS position
 * identify where the customer lives, so they are stored encrypted with the institution's data key (BP-52); city,
 * district, region and country stay in plaintext for regional reporting.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "customer_addresses")
public class CustomerAddress extends BaseEntity<UUID> implements tz.com.microfinace.keySecrets.services.PersonalDataHolder {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AddressType type;
    @Column(name = "address_line", length = 300)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyLine;
    @Column(name = "address_line_enc", length = 900)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String lineEnc;
    @Column(length = 100)
    private String city;
    @Column(length = 100)
    private String district;
    @Column(length = 100)
    private String region;
    @Column(name = "country_code", length = 2)
    private String countryCode;
    @Column(name = "latitude", precision = 10, scale = 7)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private BigDecimal legacyLatitude;
    @Column(name = "longitude", precision = 10, scale = 7)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private BigDecimal legacyLongitude;
    /** "latitude,longitude", encrypted. */
    @Column(name = "position_enc", length = 300)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String positionEnc;
    @Column(name = "is_primary", nullable = false)
    private boolean primaryAddress;

    public CustomerAddress(Customer customer, AddressType type, String line, String city, String district, String region, String countryCode,
                           BigDecimal latitude, BigDecimal longitude, boolean primaryAddress) {
        this.customer = customer;
        this.type = type;
        this.city = city;
        this.district = district;
        this.region = region;
        this.countryCode = countryCode;
        this.primaryAddress = primaryAddress;
        setLine(line);
        setPosition(latitude, longitude);
    }

    public String getLine() {
        return lineEnc != null ? crypto("line").decrypt(tenantId(), "customerAddress.line", lineEnc) : legacyLine;
    }

    public void setLine(String value) {
        tz.com.microfinace.keySecrets.services.FieldCrypto crypto = tz.com.microfinace.keySecrets.services.FieldCrypto.get();
        lineEnc = crypto == null || value == null || tenantId() == null ? null : crypto.encrypt(tenantId(), "customerAddress.line", value);
        legacyLine = lineEnc == null ? value : null;
    }

    public BigDecimal getLatitude() {
        return positionEnc != null ? position()[0] : legacyLatitude;
    }

    public BigDecimal getLongitude() {
        return positionEnc != null ? position()[1] : legacyLongitude;
    }

    public void setLatitude(BigDecimal value) {
        setPosition(value, getLongitude());
    }

    public void setLongitude(BigDecimal value) {
        setPosition(getLatitude(), value);
    }

    public void setPosition(BigDecimal latitude, BigDecimal longitude) {
        tz.com.microfinace.keySecrets.services.FieldCrypto crypto = tz.com.microfinace.keySecrets.services.FieldCrypto.get();
        boolean any = latitude != null || longitude != null;
        positionEnc = crypto == null || !any || tenantId() == null ? null
                : crypto.encrypt(tenantId(), "customerAddress.position", (latitude == null ? "" : latitude.toPlainString()) + "," + (longitude == null ? "" : longitude.toPlainString()));
        legacyLatitude = positionEnc == null ? latitude : null;
        legacyLongitude = positionEnc == null ? longitude : null;
    }

    @Override
    public boolean hasPlaintextPersonalData() {
        return legacyLine != null || legacyLatitude != null || legacyLongitude != null;
    }

    @Override
    public void encryptPersonalData() {
        String line = getLine();
        BigDecimal lat = getLatitude(), lng = getLongitude();
        lineEnc = positionEnc = null;
        setLine(line);
        setPosition(lat, lng);
    }

    private BigDecimal[] position() {
        String[] p = crypto("position").decrypt(tenantId(), "customerAddress.position", positionEnc).split(",", -1);
        return new BigDecimal[]{p[0].isEmpty() ? null : new BigDecimal(p[0]), p.length < 2 || p[1].isEmpty() ? null : new BigDecimal(p[1])};
    }

    private UUID tenantId() {
        return customer == null ? null : customer.getTenantId();
    }

    private static tz.com.microfinace.keySecrets.services.FieldCrypto crypto(String field) {
        tz.com.microfinace.keySecrets.services.FieldCrypto c = tz.com.microfinace.keySecrets.services.FieldCrypto.get();
        if (c == null) throw new IllegalStateException("Field encryption is not available to read the address " + field);
        return c;
    }
}
