package tz.com.microfinace.product.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.validation.constraints.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** A fee of a product version (BP-05 step 3). */
@Embeddable
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class ProductFee {
    @NotBlank
    @Size(max = 30)
    @Pattern(regexp = "[A-Za-z0-9_-]+", message = "Letters, digits, - and _")
    @Column(name = "code", nullable = false, length = 30)
    private String code;
    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "fee_type", nullable = false)
    private FeeType type;
    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "basis", nullable = false)
    private FeeBasis basis;
    /** Amount, or percentage for the PERCENT basis. */
    @NotNull
    @PositiveOrZero
    @Column(name = "fee_value", nullable = false, precision = 19, scale = 4)
    private BigDecimal value;
    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "charge_time", nullable = false)
    private FeeChargeTime chargeTime;
    /** VAT or excise on the fee, as a percentage; posted to TAX_PAYABLE. */
    @DecimalMin("0")
    @DecimalMax("100")
    @Column(name = "tax_rate", precision = 9, scale = 4)
    private BigDecimal taxRate;
    /** Part of the effective interest rate (IFRS 9) rather than income when charged. */
    @Column(name = "eir_included")
    private Boolean eirIncluded;
    /**
     * A withdrawal fee only: the channels it is charged on (space-separated savings channels). Empty: the counter
     * channels, cash, bank and mobile money; card payments and remittances carry their own pricing and pay it only
     * when listed here.
     */
    @Size(max = 200)
    @Column(name = "channels", length = 200)
    private String channels;

    public static final java.util.Set<String> DEFAULT_WITHDRAWAL_CHANNELS = java.util.Set.of("CASH", "BANK", "MOBILE_MONEY");
    /** Channels money leaves a savings account through that a withdrawal fee may name. */
    public static final java.util.Set<String> WITHDRAWAL_CHANNELS = java.util.Set.of("CASH", "BANK", "MOBILE_MONEY", "AGENT", "FIELD_CASH", "GROUP_MEETING", "REMITTANCE", "CARD");

    public ProductFee(String code, FeeType type, FeeBasis basis, BigDecimal value, FeeChargeTime chargeTime, BigDecimal taxRate, Boolean eirIncluded) {
        this(code, type, basis, value, chargeTime, taxRate, eirIncluded, null);
    }

    /** Whether this fee is charged on money leaving through the channel (withdrawal fees; any other fee applies as before). */
    public boolean appliesTo(String channel) {
        if (type != FeeType.WITHDRAWAL || channel == null) return true;
        return channels == null || channels.isBlank() ? DEFAULT_WITHDRAWAL_CHANNELS.contains(channel) : java.util.Arrays.asList(channels.trim().split("\\s+")).contains(channel);
    }
}
