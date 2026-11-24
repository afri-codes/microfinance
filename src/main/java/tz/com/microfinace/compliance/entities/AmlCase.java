package tz.com.microfinace.compliance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** An AML investigation of one customer (DB aml_cases), visible to compliance roles only. */
@Entity
@Table(name = "aml_cases", uniqueConstraints = @UniqueConstraint(name = "uq_aml_cases_no", columnNames = {"tenant_id", "case_no"}),
        indexes = @Index(name = "ix_aml_cases_customer", columnList = "tenant_id, customer_id, status"))
@Getter
@Setter
@NoArgsConstructor
public class AmlCase extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "case_no", nullable = false, length = 30)
    private String caseNo;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CaseStatus status = CaseStatus.OPEN;
    /** Investigation notes, newest last. */
    @Column(length = 8000)
    private String findings;
    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private CaseOutcome outcome;
    @Column(name = "closure_reason", length = 1000)
    private String closureReason;
    @Column(name = "proposed_by")
    private UUID proposedBy;
    @Column(name = "proposed_at")
    private LocalDateTime proposedAt;
    @Column(name = "closed_by")
    private UUID closedBy;
    @Column(name = "closed_at")
    private LocalDateTime closedAt;
    @Column(name = "str_id")
    private UUID strId;
}
