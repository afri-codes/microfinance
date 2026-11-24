package tz.com.microfinace.cash.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** A note or coin an institution counts in a currency; replaces the built-in list for that currency. */
@Getter
@Setter
@Entity
@Table(name = "cash_denominations", uniqueConstraints = @UniqueConstraint(name = "uq_cash_denomination", columnNames = {"tenant_id", "currency", "denomination_value"}))
public class CashDenomination extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "denomination_value", nullable = false, precision = 19, scale = 2)
    private BigDecimal value;
}
