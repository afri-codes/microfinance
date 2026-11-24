package tz.com.microfinace.payroll.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A customer enrolled as an employer's staff member (BP-45), with a net salary verified from the payroll file or the employer. */
@Entity
@Table(name = "payroll_employees", uniqueConstraints = {@UniqueConstraint(name = "uk_payroll_staff_no", columnNames = {"employer_id", "staff_no"})},
        indexes = @Index(name = "ix_payroll_employees_customer", columnList = "tenant_id, customer_id"))
@Getter
@Setter
@NoArgsConstructor
public class Employee extends BaseEntity<UUID> {
    public enum Status { ACTIVE, EXITED }

    public enum Source { PAYROLL_FILE, EMPLOYER_CONFIRMATION }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "employer_id", nullable = false)
    private UUID employerId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "staff_no", nullable = false, length = 40)
    private String staffNo;
    @Column(name = "net_salary", nullable = false, precision = 19, scale = 2)
    private BigDecimal netSalary;
    @Column(name = "salary_verified_on", nullable = false)
    private LocalDate salaryVerifiedOn;
    @Enumerated(EnumType.STRING)
    @Column(name = "verification_source", nullable = false, length = 30)
    private Source verificationSource;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;
    @Column(name = "exited_on")
    private LocalDate exitedOn;
    @Column(name = "exit_reason", length = 300)
    private String exitReason;
}
