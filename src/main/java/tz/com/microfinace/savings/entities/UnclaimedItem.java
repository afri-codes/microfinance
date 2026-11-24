package tz.com.microfinace.savings.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** One dormant account in an unclaimed-balances run (BP-16) and what happened to it. */
@Entity
@Table(name = "unclaimed_items", indexes = {@Index(name = "ix_unclaimed_items_run", columnList = "run_id"), @Index(name = "ix_unclaimed_items_account", columnList = "account_id")})
@Getter
@Setter
@NoArgsConstructor
public class UnclaimedItem extends BaseEntity<UUID> {
    /** INCLUDED goes over at sign-off; EXCLUDED stays (with the reason); TRANSFERRED moved; RESTORED given back before remittance; REMITTED paid over. */
    public enum Status { INCLUDED, EXCLUDED, TRANSFERRED, RESTORED, REMITTED }

    @Column(name = "run_id", nullable = false)
    private UUID runId;
    @Column(name = "account_id", nullable = false)
    private UUID accountId;
    @Column(name = "account_no", nullable = false, length = 40)
    private String accountNo;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "branch_id")
    private UUID branchId;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(name = "last_activity_on")
    private LocalDate lastActivityOn;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.INCLUDED;
    @Column(length = 300)
    private String note;
}
