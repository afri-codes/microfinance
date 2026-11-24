package tz.com.microfinace.ecl.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A credit-risk flag on a loan that staging uses besides days past due (BP-54): watch list and restructured move it to
 * stage 2, legal action to stage 3. Set and cleared by people, with reasons.
 */
@Entity
@Table(name = "ecl_loan_flags", indexes = @Index(name = "ix_ecl_loan_flags_loan", columnList = "tenant_id, loan_id"))
@Getter
@Setter
@NoArgsConstructor
public class LoanFlag extends BaseEntity<UUID> {
    public enum Kind { WATCH_LIST, RESTRUCTURED, LEGAL }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "loan_id", nullable = false)
    private UUID loanId;
    @Column(name = "loan_no", nullable = false, length = 30)
    private String loanNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Kind kind;
    @Column(nullable = false, length = 500)
    private String reason;
    @Column(name = "cleared_by")
    private UUID clearedBy;
    @Column(name = "cleared_at")
    private LocalDateTime clearedAt;
    @Column(name = "clear_reason", length = 500)
    private String clearReason;
}
