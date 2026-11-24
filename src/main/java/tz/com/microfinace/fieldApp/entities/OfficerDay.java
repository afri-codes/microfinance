package tz.com.microfinace.fieldApp.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** An officer's day in the field (BP-31): the GPS check-in (attendance) and the route plan of planned stops. */
@Getter
@Setter
@Entity
@Table(name = "officer_days", uniqueConstraints = @UniqueConstraint(name = "uq_officer_day", columnNames = {"tenant_id", "officer_id", "plan_date"}))
public class OfficerDay extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "officer_id", nullable = false)
    private UUID officerId;
    @Column(name = "plan_date", nullable = false)
    private LocalDate planDate;
    @Column(name = "checked_in_at")
    private LocalDateTime checkedInAt;
    @Column(name = "check_in_device", length = 100)
    private String checkInDevice;
    @Column(precision = 10, scale = 7)
    private BigDecimal latitude;
    @Column(precision = 10, scale = 7)
    private BigDecimal longitude;
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "route_stops", joinColumns = @JoinColumn(name = "officer_day_id"))
    @OrderColumn(name = "position")
    private List<RouteStop> stops = new ArrayList<>();
}
