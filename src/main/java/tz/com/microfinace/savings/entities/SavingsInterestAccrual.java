package tz.com.microfinace.savings.entities;

import tz.com.microfinace.audit.entities.NotAudited;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** One day's (or, on a minimum-balance product, one month's) interest on an account (BP-15). */
@NotAudited
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "savings_interest_accruals",
        uniqueConstraints = @UniqueConstraint(name = "uq_savings_accruals_day", columnNames = {"account_id", "accrual_date"}))
public class SavingsInterestAccrual extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "account_id", nullable = false)
    private UUID accountId;
    @Column(name = "accrual_date", nullable = false)
    private LocalDate accrualDate;
    /** Balance interest was computed on. */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;
    @Column(nullable = false, precision = 9, scale = 4)
    private BigDecimal rate;
    @Column(nullable = false)
    private int days;
    @Column(nullable = false, precision = 19, scale = 6)
    private BigDecimal amount;
}
