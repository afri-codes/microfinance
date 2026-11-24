package tz.com.microfinace.customer.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** A member of the customer's household, for affordability (BP-07 step 4). */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "household_members")
public class HouseholdMember extends BaseEntity<UUID> {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;
    @Column(nullable = false, length = 60)
    private String relationship;
    @Column(name = "age_band", length = 20)
    private String ageBand;
    @Column(name = "monthly_income_contribution", precision = 19, scale = 4)
    private BigDecimal monthlyIncomeContribution;
}
