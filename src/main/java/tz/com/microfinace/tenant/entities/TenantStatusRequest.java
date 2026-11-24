package tz.com.microfinace.tenant.entities;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** A suspension or reactivation waiting for a second platform admin (FR-TEN-08). createdBy is the maker. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "tenant_status_requests")
public class TenantStatusRequest extends BaseEntity<UUID> {

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;
    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false)
    private StatusAction action;
    @Column(name = "reason", nullable = false, length = 500)
    private String reason;
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private RequestStatus status;
    @Column(name = "decided_by")
    private UUID decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    public void decide(UUID checker, boolean approve, LocalDateTime now) {
        if (status != RequestStatus.PENDING_APPROVAL) {
            throw new AfriException("This request was already " + status, ResponseEnum.VALIDATION_ERROR);
        }
        Tenant.MakerChecker.requireDifferent(getCreatedBy(), checker);
        status = approve ? RequestStatus.APPROVED : RequestStatus.REJECTED;
        decidedBy = checker;
        decidedAt = now;
    }
}
