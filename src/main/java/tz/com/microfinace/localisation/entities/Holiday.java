package tz.com.microfinace.localisation.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.util.UUID;

/** A public holiday of the institution's calendar (BP-79 country pack): fixed ones from the pack, moveable ones added each year. */
@Entity
@Table(name = "loc_holidays", uniqueConstraints = @UniqueConstraint(name = "uq_loc_holidays", columnNames = {"tenant_id", "holiday_date"}))
@Getter
@Setter
@NoArgsConstructor
public class Holiday extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "holiday_date", nullable = false)
    private LocalDate date;
    @Column(nullable = false, length = 100)
    private String name;
    /** From the country pack (fixed date) or added by the institution (moveable feasts, one-off days). */
    @Column(nullable = false, length = 20)
    private String source;
}
