package tz.com.microfinace.opsGovernance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.util.UUID;

/** A document institutions download from the trust portal (BP-77 step 6): certificates, reports, pen-test summary, sub-processors. */
@Entity
@Table(name = "ops_trust_documents")
@Getter
@Setter
@NoArgsConstructor
public class TrustDocument extends BaseEntity<UUID> {
    public enum Type { ISO27001_CERTIFICATE, SOC2_REPORT, PCI_DSS_AOC, PEN_TEST_SUMMARY, SUBPROCESSOR_LIST, POLICY }

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Type type;
    @Column(nullable = false, length = 200)
    private String title;
    @Column(name = "file_id", nullable = false)
    private UUID fileId;
    @Column(name = "valid_from")
    private LocalDate validFrom;
    @Column(name = "valid_until")
    private LocalDate validUntil;
    @Column(nullable = false)
    private boolean published;
}
