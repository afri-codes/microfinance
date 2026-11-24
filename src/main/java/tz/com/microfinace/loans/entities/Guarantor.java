package tz.com.microfinace.loans.entities;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Transient;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;
import tz.com.microfinace.keySecrets.services.Sealing;

/**
 * A guarantor (BP-19 step 5): an existing customer or an outside person. Also the request and response shape: JSON
 * carries the plain phone and ID number, which the application encrypts with its institution's key before saving
 * ({@link #seal}); stored values are decrypted when read (BP-52).
 */
@Embeddable
@Getter
@Setter
@NoArgsConstructor
public class Guarantor {
    /** Set when the guarantor is a customer of the institution. */
    @Column(name = "customer_id")
    private UUID customerId;
    @NotBlank
    @Size(max = 150)
    @Column(name = "name", nullable = false, length = 150)
    private String name;
    @Size(max = 30)
    @Transient
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String phone;
    @Size(max = 40)
    @Transient
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String idNumber;
    /** Before field encryption: plaintext, cleared when sealed. */
    @Column(name = "phone", length = 30)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyPhone;
    @Column(name = "phone_enc", length = 300)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String phoneEnc;
    @Column(name = "id_number", length = 40)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyIdNumber;
    @Column(name = "id_number_enc", length = 300)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String idNumberEnc;
    @Size(max = 50)
    @Column(name = "relationship", length = 50)
    private String relationship;
    @PositiveOrZero
    @Column(name = "guaranteed_amount", precision = 19, scale = 2)
    private BigDecimal guaranteedAmount;
    /** The guarantor signed the guarantee (BP-19 step 7). */
    @Column(name = "accepted")
    private Boolean accepted;

    public Guarantor(UUID customerId, String name, String phone, String idNumber, String relationship, BigDecimal guaranteedAmount,
                     Boolean accepted) {
        this.customerId = customerId;
        this.name = name;
        this.phone = phone;
        this.idNumber = idNumber;
        this.relationship = relationship;
        this.guaranteedAmount = guaranteedAmount;
        this.accepted = accepted;
    }

    public String getPhone() {
        return phone != null ? phone : phoneEnc != null ? Sealing.open("loans.guarantor.phone", phoneEnc) : legacyPhone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getIdNumber() {
        return idNumber != null ? idNumber : idNumberEnc != null ? Sealing.open("loans.guarantor.idNumber", idNumberEnc) : legacyIdNumber;
    }

    public void setIdNumber(String idNumber) {
        this.idNumber = idNumber;
    }

    /** Encrypts the phone and ID number with the application's institution key into the stored columns. */
    public void seal(UUID tenantId) {
        String p = getPhone(), id = getIdNumber();
        phoneEnc = Sealing.seal(tenantId, "loans.guarantor.phone", p);
        legacyPhone = phoneEnc == null ? p : null;
        idNumberEnc = Sealing.seal(tenantId, "loans.guarantor.idNumber", id);
        legacyIdNumber = idNumberEnc == null ? id : null;
    }

    @JsonIgnore
    public boolean hasPlaintextPersonalData() {
        return legacyPhone != null || legacyIdNumber != null;
    }
}
