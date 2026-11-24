package tz.com.microfinace.remittances.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A licensed money transfer operator or correspondent the institution receives remittances from and sends them through
 * (BP-59): its partner client (open banking registration), the ledger account its prefunded settlement balance is kept
 * in, the currencies it handles, its endpoint for outbound transfers and the fee charged on them. Approved by two people.
 */
@Entity
@Table(name = "remittance_partners")
@Getter
@Setter
@NoArgsConstructor
public class RemittancePartner extends BaseEntity<UUID> {
    public enum Status { PROPOSED, ACTIVE, SUSPENDED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false, length = 200)
    private String name;
    /** Licence or registration with its regulator (due diligence). */
    @Column(name = "licence_ref", nullable = false, length = 100)
    private String licenceRef;
    @Column(nullable = false, length = 2)
    private String country;
    @Column(name = "client_id", nullable = false, length = 60)
    private String clientId;
    @Column(name = "settlement_account", nullable = false, length = 40)
    private String settlementAccount = "1170";
    /** Space-separated ISO currency codes, e.g. "USD EUR GBP". */
    @Column(nullable = false, length = 100)
    private String currencies;
    /** Where outbound remittances are sent (POST {url}/remittances). */
    @Column(name = "endpoint_url", length = 300)
    private String endpointUrl;
    @Column(name = "fee_flat", nullable = false, precision = 19, scale = 2)
    private BigDecimal feeFlat = BigDecimal.ZERO;
    @Column(name = "fee_percent", nullable = false, precision = 9, scale = 4)
    private BigDecimal feePercent = BigDecimal.ZERO;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PROPOSED;
    @Column(name = "proposed_by", nullable = false)
    private UUID proposedBy;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
}
