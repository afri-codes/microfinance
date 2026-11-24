package tz.com.microfinace.privacy.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** A data subject request with its legal deadline, identity check, outcome and evidence (BP-49, FR-CMP-08). */
@Entity
@Table(name = "data_subject_requests", indexes = @Index(name = "ix_dsr_tenant_status", columnList = "tenant_id, status, due_date"))
@Getter
@Setter
@NoArgsConstructor
public class DataSubjectRequest extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "request_no", nullable = false, length = 30)
    private String requestNo;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private DsrType type;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DsrStatus status;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ConsentChannel channel;
    @Column(length = 1000)
    private String details;
    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;
    @Column(name = "verified_by")
    private UUID verifiedBy;
    @Column(name = "verified_at")
    private LocalDateTime verifiedAt;
    @Column(name = "verification_method", length = 100)
    private String verificationMethod;
    /** What was done, and the legal exceptions that limited it (AML retention, active loan, legal hold). */
    @Column(length = 2000)
    private String outcome;
    /** SHA-256 of the export package given to the customer (access, portability). */
    @Column(name = "export_sha256", length = 64)
    private String exportSha256;
    @Column(name = "completed_by")
    private UUID completedBy;
    @Column(name = "completed_at")
    private LocalDateTime completedAt;
}
