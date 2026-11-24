package tz.com.microfinace.loans.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import tz.com.microfinace.audit.entities.NotAudited;

import java.util.UUID;

/** A schedule as it stood before it was replaced (DB loan_schedules, BP-24: the old version is kept), as JSON rows. */
@Entity
@NotAudited
@Table(name = "loan_schedule_versions", uniqueConstraints = @UniqueConstraint(name = "uq_loan_schedule_versions", columnNames = {"loan_id", "version_no"}))
@Getter
@Setter
@NoArgsConstructor
public class LoanScheduleVersion extends BaseEntity<UUID> {
    @Column(name = "loan_id", nullable = false)
    private UUID loanId;
    @Column(name = "version_no", nullable = false)
    private int versionNo;
    /** ORIGINAL, RESTRUCTURE ... the reason this version was made. */
    @Column(nullable = false, length = 20)
    private String reason;
    @Column(nullable = false, columnDefinition = "text")
    private String rows;
}
