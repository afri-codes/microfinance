package tz.com.microfinace.savings.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Unclaimed balances (BP-16): dormant accounts without customer activity for the statutory period, listed, signed off
 * by compliance (someone other than the preparer), moved to unclaimed balances payable and remitted to the authority.
 */
@Entity
@Table(name = "unclaimed_runs", uniqueConstraints = @UniqueConstraint(name = "uk_unclaimed_run_no", columnNames = {"tenant_id", "run_no"}))
@Getter
@Setter
@NoArgsConstructor
public class UnclaimedRun extends BaseEntity<UUID> {
    public enum Status { PREPARED, TRANSFERRED, REMITTED, CANCELLED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "run_no", nullable = false, length = 30)
    private String runNo;
    @Column(name = "as_of", nullable = false)
    private LocalDate asOf;
    /** No customer activity for this many months (the regulator's statutory period). */
    @Column(name = "statutory_months", nullable = false)
    private Integer statutoryMonths;
    /** e.g. "Bank of Tanzania", "Unclaimed Financial Assets Authority". */
    @Column(nullable = false, length = 150)
    private String authority;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PREPARED;
    @Column(name = "prepared_by", nullable = false)
    private UUID preparedBy;
    @Column(name = "signed_off_by")
    private UUID signedOffBy;
    @Column(name = "signed_off_at")
    private LocalDateTime signedOffAt;
    @Column(name = "remitted_by")
    private UUID remittedBy;
    @Column(name = "remitted_on")
    private LocalDate remittedOn;
    @Column(name = "remittance_reference", length = 100)
    private String remittanceReference;
}
