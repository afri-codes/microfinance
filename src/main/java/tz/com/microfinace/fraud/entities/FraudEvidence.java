package tz.com.microfinace.fraud.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** A piece of a case's evidence (BP-39): an extract of the audit trail or of devices and GPS, a document, a note; hashed when added. */
@Entity
@Table(name = "fraud_evidence", indexes = @Index(name = "ix_fraud_evidence_case", columnList = "case_id"))
@Getter
@Setter
@NoArgsConstructor
public class FraudEvidence extends BaseEntity<UUID> {
    public enum Kind { AUDIT_TRAIL, DEVICES_AND_GPS, DOCUMENT, NOTE }

    @Column(name = "case_id", nullable = false)
    private UUID caseId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Kind kind;
    @Column(nullable = false, length = 300)
    private String description;
    @Column(columnDefinition = "text")
    private String content;
    @Column(name = "file_id")
    private UUID fileId;
    @Column(nullable = false, length = 64)
    private String sha256;
}
