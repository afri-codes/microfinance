package tz.com.microfinace.payroll.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * An employer whose staff borrow against their salary (BP-45): the agreement, the HR contact, the payroll day, the
 * share of net salary that may go to loan deductions, whether it guarantees its staff's loans, and what its scorecard
 * rests on. Approved by two people.
 */
@Entity
@Table(name = "payroll_employers")
@Getter
@Setter
@NoArgsConstructor
public class Employer extends BaseEntity<UUID> {
    public enum Status { PROPOSED, ACTIVE, SUSPENDED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "employer_no", nullable = false, length = 30)
    private String employerNo;
    @Column(nullable = false, length = 200)
    private String name;
    @Column(name = "registration_no", nullable = false, length = 60)
    private String registrationNo;
    @Column(length = 60)
    private String sector;
    @Column(name = "agreement_file_id", nullable = false)
    private UUID agreementFileId;
    @Column(name = "hr_contact_name", nullable = false, length = 200)
    private String hrContactName;
    @Column(name = "hr_contact_phone", length = 30)
    private String hrContactPhone;
    @Column(name = "hr_contact_email", length = 200)
    private String hrContactEmail;
    /** Day of the month salaries are paid (1-28). */
    @Column(name = "payroll_day", nullable = false)
    private int payrollDay;
    /** At most this share of an employee's net salary goes to loan deductions. */
    @Column(name = "deduction_cap_percent", nullable = false, precision = 9, scale = 4)
    private BigDecimal deductionCapPercent;
    @Column(name = "employer_guarantee", nullable = false)
    private boolean employerGuarantee;
    @Column(name = "years_in_operation", nullable = false)
    private int yearsInOperation;
    @Column(nullable = false)
    private int employees;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PROPOSED;
    @Column(name = "proposed_by", nullable = false)
    private UUID proposedBy;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
}
