package tz.com.microfinace.payment.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * An institution's connection to a bank or instant-payment rail (BP-58): the scheme, its endpoint, the institution's
 * own agent (BIC) and settlement account, its structured address, and the confirmation-of-payee thresholds. The
 * signing secret is kept in Vault (integration secret "payment-rail").
 */
@Getter
@Setter
@Entity
@Table(name = "payment_rail_settings", uniqueConstraints = @UniqueConstraint(name = "uq_payment_rail_tenant", columnNames = "tenant_id"))
public class RailSettings extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** TIPS, MOJALOOP, PAPSS, SEPA_INSTANT, BANK_H2H ... (the adapter's scheme). */
    @Column(nullable = false, length = 20)
    private String scheme;
    @Column(name = "endpoint_url", nullable = false, length = 300)
    private String endpointUrl;
    @Column(name = "our_bic", nullable = false, length = 11)
    private String ourBic;
    @Column(name = "our_account", nullable = false, length = 40)
    private String ourAccount;
    @Column(name = "our_name", nullable = false, length = 140)
    private String ourName;
    @Column(name = "our_town", nullable = false, length = 35)
    private String ourTown;
    @Column(name = "our_country", nullable = false, length = 2)
    private String ourCountry;
    /** Name similarity at or above this is a MATCH. */
    @Column(name = "match_threshold", nullable = false, precision = 4, scale = 3)
    private BigDecimal matchThreshold = new BigDecimal("0.930");
    /** At or above this (and below a match) is a CLOSE_MATCH; below is NO_MATCH. */
    @Column(name = "close_match_threshold", nullable = false, precision = 4, scale = 3)
    private BigDecimal closeMatchThreshold = new BigDecimal("0.800");
    @Column(nullable = false)
    private boolean active = true;
}
