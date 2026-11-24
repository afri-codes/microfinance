package tz.com.microfinace.creditLines.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A month's statement of a credit line (BP-68): the balance, the minimum payment and its due date. */
@Entity
@Table(name = "credit_line_statements", uniqueConstraints = @UniqueConstraint(name = "uq_credit_line_statements", columnNames = {"line_id", "statement_date"}))
@Getter
@Setter
@NoArgsConstructor
public class LineStatement extends BaseEntity<UUID> {
    public enum Status { OPEN, PAID, MISSED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "line_id", nullable = false)
    private UUID lineId;
    @Column(name = "statement_date", nullable = false)
    private LocalDate statementDate;
    @Column(name = "principal", nullable = false, precision = 19, scale = 2)
    private BigDecimal principal;
    @Column(name = "interest", nullable = false, precision = 19, scale = 2)
    private BigDecimal interest;
    @Column(name = "minimum_due", nullable = false, precision = 19, scale = 2)
    private BigDecimal minimumDue;
    @Column(name = "due_on", nullable = false)
    private LocalDate dueOn;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal paid = BigDecimal.ZERO;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.OPEN;
}
