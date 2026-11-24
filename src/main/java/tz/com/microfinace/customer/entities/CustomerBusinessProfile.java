package tz.com.microfinace.customer.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** Business profile and cash flow of a business customer or self-employed individual. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "customer_business_profiles")
public class CustomerBusinessProfile extends BaseEntity<UUID> {

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false, unique = true)
    private Customer customer;
    @Column(name = "business_type", length = 100)
    private String businessType;
    @Column(name = "years_in_business")
    private Integer yearsInBusiness;
    @Column(name = "monthly_revenue", precision = 19, scale = 4)
    private BigDecimal monthlyRevenue;
    @Column(name = "monthly_expenses", precision = 19, scale = 4)
    private BigDecimal monthlyExpenses;
    @Column(name = "registration_no", length = 60)
    private String registrationNo;
}
