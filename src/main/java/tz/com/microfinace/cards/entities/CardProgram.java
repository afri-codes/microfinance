package tz.com.microfinace.cards.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * The institution's debit card programme with its card processor: the processor's partner client (it calls the
 * authorisation API with it), its issuing endpoint, and the limits a new card gets. The processor holds the card
 * numbers; the institution never sees them (PCI DSS scope stays with the processor).
 */
@Entity
@Table(name = "card_programs", uniqueConstraints = @UniqueConstraint(name = "uk_card_program_tenant", columnNames = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class CardProgram extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "product_name", nullable = false, length = 100)
    private String productName;
    @Column(name = "processor_name", nullable = false, length = 100)
    private String processorName;
    @Column(name = "processor_client_id", nullable = false, length = 60)
    private String processorClientId;
    /** Cards are ordered with POST {url}/cards. */
    @Column(name = "processor_url", nullable = false, length = 300)
    private String processorUrl;
    @Column(name = "per_transaction_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal perTransactionLimit;
    @Column(name = "daily_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal dailyLimit;
    @Column(name = "atm_daily_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal atmDailyLimit;
    /** The country of the institution: payments elsewhere need the card's "abroad" switch. */
    @Column(name = "home_country", nullable = false, length = 2)
    private String homeCountry = "TZ";
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Column(nullable = false)
    private boolean enabled = true;
    /** Fees (E-44): charged to the card's account; empty = none. */
    @Column(name = "issuance_fee", precision = 19, scale = 2)
    private BigDecimal issuanceFee;
    @Column(name = "annual_fee", precision = 19, scale = 2)
    private BigDecimal annualFee;
    @Column(name = "atm_withdrawal_fee", precision = 19, scale = 2)
    private BigDecimal atmWithdrawalFee;
    /** On payments in another currency, as a percentage of the billed amount. */
    @Column(name = "foreign_fee_percent", precision = 7, scale = 4)
    private BigDecimal foreignFeePercent;
    /** Days after clearing in which a customer may dispute a payment (card scheme rules, typically 120). */
    @Column(name = "dispute_window_days")
    private Integer disputeWindowDays;
}
