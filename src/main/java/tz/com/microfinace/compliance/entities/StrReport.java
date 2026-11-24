package tz.com.microfinace.compliance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** A suspicious transaction report in the FIU's goAML XML (DB str_reports). */
@Entity
@Table(name = "str_reports", indexes = @Index(name = "ix_str_reports_case", columnList = "case_id"))
@Getter
@Setter
@NoArgsConstructor
public class StrReport extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "case_id", nullable = false)
    private UUID caseId;
    @Column(name = "report_no", nullable = false, length = 30)
    private String reportNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StrStatus status = StrStatus.DRAFT;
    @Column(nullable = false, length = 2000)
    private String reason;
    @Column(name = "action_taken", length = 1000)
    private String actionTaken;
    /** goAML XML. */
    @Column(name = "goaml_xml", nullable = false, columnDefinition = "text")
    private String goamlXml;
    @Column(name = "submitted_by")
    private UUID submittedBy;
    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;
    @Column(name = "fiu_reference", length = 100)
    private String fiuReference;
}
