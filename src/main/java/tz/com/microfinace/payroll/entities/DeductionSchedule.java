package tz.com.microfinace.payroll.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** What an employer is to deduct in one payroll cycle (BP-45), sent to it, then reconciled with what it remits. */
@Entity
@Table(name = "payroll_deduction_schedules", uniqueConstraints = @UniqueConstraint(name = "uk_payroll_schedule_period", columnNames = {"employer_id", "period"}))
@Getter
@Setter
@NoArgsConstructor
public class DeductionSchedule extends BaseEntity<UUID> {
    public enum Status { GENERATED, SENT, REMITTED, PARTIAL }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "employer_id", nullable = false)
    private UUID employerId;
    /** YYYY-MM. */
    @Column(nullable = false, length = 7)
    private String period;
    @Column(name = "payroll_date", nullable = false)
    private LocalDate payrollDate;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal expected;
    @Column(precision = 19, scale = 2)
    private BigDecimal received;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.GENERATED;
    @Column(name = "sent_at")
    private LocalDateTime sentAt;
    @Column(name = "remittance_reference", length = 100)
    private String remittanceReference;
    @Column(name = "remitted_at")
    private LocalDateTime remittedAt;
}
