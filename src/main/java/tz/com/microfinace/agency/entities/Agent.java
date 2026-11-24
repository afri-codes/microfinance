package tz.com.microfinace.agency.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A banking agent (BP-73): a shop that takes customers' cash in and pays it out against its e-float with the
 * institution. Onboarded after KYB, with its operator, location, limits and commission terms.
 */
@Getter
@Setter
@Entity
@Table(name = "agents", uniqueConstraints = @UniqueConstraint(name = "uq_agent_code", columnNames = {"tenant_id", "code"}))
public class Agent extends BaseEntity<UUID> {
    public enum Status { PENDING, ACTIVE, SUSPENDED, CLOSED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(nullable = false, length = 20)
    private String code;
    @Column(name = "business_name", nullable = false, length = 200)
    private String businessName;
    @Column(name = "registration_no", length = 50)
    private String registrationNo;
    @Column(length = 20)
    private String phone;
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;
    /** The staff user account the agent's operator signs in with. */
    @Column(name = "operator_user_id", nullable = false)
    private UUID operatorUserId;
    @Column(precision = 10, scale = 7)
    private BigDecimal latitude;
    @Column(precision = 10, scale = 7)
    private BigDecimal longitude;
    @Column(name = "kyb_file_id")
    private UUID kybFileId;
    @Column(name = "trained_on")
    private java.time.LocalDate trainedOn;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PENDING;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "max_float", nullable = false, precision = 19, scale = 2)
    private BigDecimal maxFloat;
    @Column(name = "low_float_alert", nullable = false, precision = 19, scale = 2)
    private BigDecimal lowFloatAlert;
    @Column(name = "per_transaction_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal perTransactionLimit;
    @Column(name = "daily_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal dailyLimit;
    @Column(name = "commission_percent", nullable = false, precision = 9, scale = 4)
    private BigDecimal commissionPercent;
    @Column(name = "commission_min", nullable = false, precision = 19, scale = 2)
    private BigDecimal commissionMin;
    @Column(name = "commission_max", nullable = false, precision = 19, scale = 2)
    private BigDecimal commissionMax;
    @Column(name = "approved_by")
    private UUID approvedBy;
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;
    @Column(name = "status_reason", length = 500)
    private String statusReason;
    @Version
    private Long version;
}
