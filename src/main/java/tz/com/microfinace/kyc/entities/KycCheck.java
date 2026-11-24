package tz.com.microfinace.kyc.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** A verification step (BP-08 steps 1-3): by a provider through the integration hub, or recorded by a KYC officer. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "kyc_checks")
public class KycCheck extends BaseEntity<UUID> {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "kyc_profile_id", nullable = false)
    private KycProfile profile;
    @Enumerated(EnumType.STRING)
    @Column(name = "check_type", nullable = false)
    private CheckType checkType;
    /** Provider name, or MANUAL when recorded by a KYC officer. */
    @Column(nullable = false, length = 60)
    private String provider;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CheckResult result;
    @Column(precision = 5, scale = 4)
    private BigDecimal score;
    @Column(length = 500)
    private String note;
    @Column(name = "checked_at", nullable = false)
    private LocalDateTime checkedAt;
}
