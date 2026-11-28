package tz.com.microfinace.islamicFinance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.util.UUID;

/** The venture's result for one period, with its evidence; verified by a second person before anything is booked. */
@Entity
@Table(name = "mudarabah_declarations", uniqueConstraints = @UniqueConstraint(name = "uk_mudarabah_period", columnNames = {"contract_id", "period"}))
@Getter
@Setter
@NoArgsConstructor
public class MudarabahDeclaration extends BaseEntity<UUID> {
    public enum Status { DECLARED, VERIFIED, SETTLED, REJECTED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "contract_id", nullable = false)
    private UUID contractId;
    /** e.g. 2026-Q4 or 2026-11 */
    @Column(nullable = false, length = 10)
    private String period;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal revenue;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal expenses;
    /** revenue - expenses; negative is a loss */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal result;
    @Column(name = "institution_share", nullable = false, precision = 19, scale = 2)
    private BigDecimal institutionShare = BigDecimal.ZERO;
    /** A loss from the customer's negligence or breach is theirs, not the capital's. */
    @Column(nullable = false)
    private boolean negligence;
    @Column(name = "evidence_file_id")
    private UUID evidenceFileId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.DECLARED;
    @Column(name = "verified_by")
    private UUID verifiedBy;
    @Column(name = "journal_id")
    private UUID journalId;
    @Column(length = 500)
    private String note;
}
