package tz.com.microfinace.reporting.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One version of a return for a period (BP-40): the data as at the reporting date, the validation results (failures are
 * exceptions to clear with a reason), reviewed by finance or compliance, approved by the CEO or delegate (a third
 * person), exported and submitted; the exact file sent is archived with its SHA-256. A resubmission is a new version.
 */
@Entity
@Table(name = "reg_returns", uniqueConstraints = @UniqueConstraint(name = "uq_reg_returns", columnNames = {"tenant_id", "template_code", "period", "version"}))
@Getter
@Setter
@NoArgsConstructor
public class RegulatoryReturn extends BaseEntity<UUID> {
    public enum Status { EXCEPTIONS, GENERATED, REVIEWED, APPROVED, SUBMITTED, SUPERSEDED, DISCARDED }

    public enum Format { XML, CSV, PDF, XLSX, XBRL }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "obligation_id", nullable = false)
    private UUID obligationId;
    @Column(name = "template_code", nullable = false, length = 50)
    private String templateCode;
    /** 2026-10, 2026-Q3 or 2026. */
    @Column(nullable = false, length = 10)
    private String period;
    @Column(name = "reporting_date", nullable = false)
    private LocalDate reportingDate;
    @Column(name = "due_on", nullable = false)
    private LocalDate dueOn;
    @Column(nullable = false)
    private int version;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;
    /** The sections: {"PORTFOLIO_QUALITY":{"title":..,"metrics":{..},"table":{..}},...} */
    @Column(nullable = false, columnDefinition = "text")
    private String data;
    /** [{"code":..,"description":..,"passed":..,"detail":..,"clearance":..,"clearedBy":..}] */
    @Column(nullable = false, columnDefinition = "text")
    private String validations;
    @Column(name = "generated_by", nullable = false)
    private UUID generatedBy;
    @Column(name = "reviewed_by")
    private UUID reviewedBy;
    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;
    @Column(name = "review_comment", length = 1000)
    private String reviewComment;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Format format;
    @Column(name = "file_id")
    private UUID fileId;
    @Column(name = "file_name", length = 200)
    private String fileName;
    @Column(name = "file_sha256", length = 64)
    private String fileSha256;
    @Column(name = "submission_channel", length = 20)
    private String submissionChannel;
    @Column(name = "submission_reference", length = 100)
    private String submissionReference;
    @Column(name = "submitted_by")
    private UUID submittedBy;
    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;
    @Column(name = "resubmission_reason", length = 1000)
    private String resubmissionReason;
}
