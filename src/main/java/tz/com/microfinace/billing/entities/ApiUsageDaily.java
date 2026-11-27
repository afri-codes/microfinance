package tz.com.microfinace.billing.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.util.UUID;

/** API calls of one institution on one day (BP-02 metering, BP-46 usage monitoring and billing). */
@Entity
@Table(name = "api_usage_daily", uniqueConstraints = @UniqueConstraint(name = "uk_api_usage_daily", columnNames = {"tenant_id", "usage_date"}))
@Getter
@Setter
@NoArgsConstructor
@tz.com.microfinace.audit.entities.NotAudited
public class ApiUsageDaily {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", columnDefinition = "uuid DEFAULT gen_random_uuid()")
    private UUID id;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "usage_date", nullable = false)
    private LocalDate usageDate;
    @Column(nullable = false)
    private long calls;
}
