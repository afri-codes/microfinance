package tz.com.microfinace.eod.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.util.UUID;

/** An institution's last closed business date; the next end-of-day is for the day after it. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "business_days", uniqueConstraints = @UniqueConstraint(name = "uq_business_days_tenant", columnNames = "tenant_id"))
public class BusinessDay extends BaseEntity<UUID> {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "last_closed_date")
    private LocalDate lastClosedDate;
    @Version
    private Long version;
}
