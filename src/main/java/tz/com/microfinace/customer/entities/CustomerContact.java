package tz.com.microfinace.customer.entities;

import tz.com.microfinace.keySecrets.services.Sealing;
import tz.com.microfinace.keySecrets.services.PersonalDataHolder;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** Next of kin or reference person. The phone is encrypted with the customer's institution key (BP-52). */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "customer_contacts")
public class CustomerContact extends BaseEntity<UUID> implements PersonalDataHolder {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ContactType type;
    @Column(nullable = false, length = 200)
    private String name;
    @Column(name = "phone", length = 20)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String legacyPhone;
    @Column(name = "phone_enc", length = 300)
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private String phoneEnc;
    @Column(length = 60)
    private String relationship;

    public CustomerContact(Customer customer, ContactType type, String name, String phone, String relationship) {
        this.customer = customer; // first: the phone is encrypted with the customer's institution key
        this.type = type;
        this.name = name;
        this.relationship = relationship;
        setPhone(phone);
    }

    // ---------------------------------------------------------------- encrypted personal data (BP-52)

    public String getPhone() {
        return phoneEnc != null ? Sealing.open("customer.contact.phone", phoneEnc) : legacyPhone;
    }

    public void setPhone(String value) {
        phoneEnc = Sealing.seal(customer.getTenantId(), "customer.contact.phone", value);
        legacyPhone = phoneEnc == null ? value : null;
    }

    @Override
    public boolean hasPlaintextPersonalData() {
        return legacyPhone != null;
    }

    @Override
    public void encryptPersonalData() {
        setPhone(getPhone());
    }
}
