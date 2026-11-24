package tz.com.microfinace.insurance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A policy on one loan (BP-45): registered with the insurer (its policy number), its premium remitted once, claimed at most once. */
@Entity
@Table(name = "insurance_policies", uniqueConstraints = @UniqueConstraint(name = "uk_policy_loan_cover", columnNames = {"loan_id", "cover_id"}),
        indexes = @Index(name = "ix_policies_status", columnList = "tenant_id, status"))
@Getter
@Setter
@NoArgsConstructor
public class InsurancePolicy extends BaseEntity<UUID> {
    public enum Status { PENDING_REGISTRATION, ACTIVE, CLAIMED, EXPIRED, LAPSED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "policy_ref", nullable = false, length = 30)
    private String policyRef;
    @Column(name = "insurer_policy_no", length = 60)
    private String insurerPolicyNo;
    @Column(name = "cover_id", nullable = false)
    private UUID coverId;
    @Column(name = "insurer_id", nullable = false)
    private UUID insurerId;
    @Enumerated(EnumType.STRING)
    @Column(name = "cover_type", nullable = false, length = 20)
    private InsuranceCover.CoverType coverType;
    @Column(name = "loan_id", nullable = false)
    private UUID loanId;
    @Column(name = "loan_no", nullable = false, length = 40)
    private String loanNo;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "sum_insured", nullable = false, precision = 19, scale = 2)
    private BigDecimal sumInsured;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal premium;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;
    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 25)
    private Status status = Status.PENDING_REGISTRATION;
    @Column(name = "remittance_id")
    private UUID remittanceId;
}
