package tz.com.microfinace.tenant.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** Operating defaults of a tenant: currency, time zone, language, fiscal year, interest method. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "tenant_settings")
public class TenantSettings extends BaseEntity<UUID> {

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tenant_id", nullable = false, unique = true)
    private Tenant tenant;
    /** ISO 4217, e.g. TZS. */
    @Column(name = "base_currency", nullable = false, length = 3)
    private String baseCurrency;
    /** IANA zone, e.g. Africa/Dar_es_Salaam; end-of-day runs in this zone. */
    @Column(name = "time_zone", nullable = false, length = 40)
    private String timeZone;
    @Column(name = "locale_default", nullable = false, length = 10)
    private String localeDefault;
    @Column(name = "fiscal_year_start_month", nullable = false)
    private Integer fiscalYearStartMonth;
    @Enumerated(EnumType.STRING)
    @Column(name = "interest_method_default", nullable = false)
    private InterestMethod interestMethodDefault;
}
