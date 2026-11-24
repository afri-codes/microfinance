package tz.com.microfinace.payroll.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** One employee's loan deduction in a cycle: expected, received, and how it reconciled. */
@Entity
@Table(name = "payroll_deduction_lines", indexes = @Index(name = "ix_payroll_lines_schedule", columnList = "schedule_id"))
@Getter
@Setter
@NoArgsConstructor
public class DeductionLine extends BaseEntity<UUID> {
    public enum Status { PENDING, PAID, SHORT, UNPAID }

    @Column(name = "schedule_id", nullable = false)
    private UUID scheduleId;
    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;
    @Column(name = "staff_no", nullable = false, length = 40)
    private String staffNo;
    @Column(name = "loan_id", nullable = false)
    private UUID loanId;
    @Column(name = "loan_no", nullable = false, length = 40)
    private String loanNo;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal expected;
    @Column(precision = 19, scale = 2)
    private BigDecimal received;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PENDING;
    @Column(length = 300)
    private String note;
}
