package tz.com.microfinace.legalRecovery.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.util.UUID;

/** A step of a legal case with its date and documents (BP-29: every legal step tracked). */
@Entity
@Table(name = "legal_steps", indexes = @Index(name = "ix_legal_steps_case", columnList = "case_id, step_date"))
@Getter
@Setter
@NoArgsConstructor
public class LegalStep extends BaseEntity<UUID> {
    public enum Type { DEMAND_NOTICE, REPOSSESSION_NOTICE_SERVED, FILED_IN_COURT, HEARING, JUDGMENT, REPOSSESSED, VALUED, AUCTION_ADVERTISED, OTHER }

    @Column(name = "case_id", nullable = false)
    private UUID caseId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private Type type;
    @Column(name = "step_date", nullable = false)
    private LocalDate stepDate;
    @Column(nullable = false, length = 1000)
    private String note;
    @Column(name = "file_ids", length = 1000)
    private String fileIds;
}
