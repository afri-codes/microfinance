package tz.com.microfinace.opsGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/**
 * Due diligence before a contract, or the yearly review of a critical supplier (BP-76): security certificates and
 * pen-test summary collected, financial health, data location, sub-processors, exit options, findings and the outcome.
 */
@Entity
@Table(name = "ops_supplier_assessments", indexes = @Index(name = "ix_ops_supplier_assessments", columnList = "supplier_id"))
@Getter
@Setter
@NoArgsConstructor
public class SupplierAssessment extends BaseEntity<UUID> {
    public enum Kind { DUE_DILIGENCE, ANNUAL_REVIEW }

    public enum Outcome { APPROVED, APPROVED_WITH_CONDITIONS, REJECTED }

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Kind kind;
    /** [{"name":"ISO 27001","fileId":"..","expiresOn":"2027-06-30"}] */
    @Column(columnDefinition = "text")
    private String certificates;
    @Column(name = "pen_test_file_id")
    private UUID penTestFileId;
    @Column(name = "financial_health", length = 500)
    private String financialHealth;
    @Column(name = "data_location_confirmed", nullable = false)
    private boolean dataLocationConfirmed;
    @Column(name = "sub_processors_reviewed", nullable = false)
    private boolean subProcessorsReviewed;
    @Column(name = "exit_options", length = 1000)
    private String exitOptions;
    @Column(length = 2000)
    private String findings;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Outcome outcome;
    @Column(length = 1000)
    private String conditions;
}
