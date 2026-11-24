package tz.com.microfinace.customer.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** Employment and income of a salaried customer; feeds affordability (BP-18). */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "customer_employment")
public class CustomerEmployment extends BaseEntity<UUID> {

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false, unique = true)
    private Customer customer;
    @Column(name = "employer_name", length = 200)
    private String employerName;
    @Column(length = 100)
    private String occupation;
    @Column(name = "monthly_income", precision = 19, scale = 4)
    private BigDecimal monthlyIncome;
    @Column(nullable = false)
    private boolean verified;
}
