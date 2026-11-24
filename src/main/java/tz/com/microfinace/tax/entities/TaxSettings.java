package tz.com.microfinace.tax.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/**
 * The institution's tax registration and e-invoicing (BP-57): where the authority requires electronic receipts (TRA
 * EFDMS in Tanzania, KRA eTIMS in Kenya) every posting that charges VAT or excise is sent and the authority's reference
 * kept. The credentials are in Vault ("tax-authority").
 */
@Entity
@Table(name = "tax_settings", uniqueConstraints = @UniqueConstraint(name = "uq_tax_settings_tenant", columnNames = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class TaxSettings extends BaseEntity<UUID> {
    public enum Authority { NONE, TRA_EFDMS, KRA_ETIMS }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** Taxpayer identification number (TIN in Tanzania, KRA PIN in Kenya). */
    @Column(name = "taxpayer_id", length = 30)
    private String taxpayerId;
    @Column(name = "vat_number", length = 30)
    private String vatNumber;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Authority authority = Authority.NONE;
    @Column(name = "endpoint_url", length = 300)
    private String endpointUrl;
    /** The registered device or branch of the authority's system (EFD serial, eTIMS branch/device id). */
    @Column(name = "device_id", length = 60)
    private String deviceId;
    @Column(name = "e_invoicing", nullable = false)
    private boolean eInvoicing;
    @Column(name = "receipt_seq", nullable = false)
    private long receiptSeq;
}
