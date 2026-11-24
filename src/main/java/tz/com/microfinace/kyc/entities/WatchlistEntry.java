package tz.com.microfinace.kyc.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;
import java.time.LocalDate;
import java.util.UUID;

/** A person or entity on a screening list. tenantId null = a global list loaded by the platform (sanctions, PEP);
 * otherwise an institution's own blacklist or watchlist. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "watchlist_entries", indexes = @Index(name = "idx_watchlist_entries_tenant", columnList = "tenant_id"))
public class WatchlistEntry extends BaseEntity<UUID> {

    @Column(name = "tenant_id")
    private UUID tenantId;
    /** e.g. UN_SANCTIONS, OFAC_SDN, TZ_PEP, INTERNAL_BLACKLIST. */
    @Column(name = "list_name", nullable = false, length = 60)
    private String listName;
    /** Version or date of the list the entry came from; kept with every hit. */
    @Column(name = "list_version", nullable = false, length = 40)
    private String listVersion;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ListCategory category;
    @Column(name = "full_name", nullable = false, length = 300)
    private String fullName;
    @Column(name = "id_number", length = 60)
    private String idNumber;
    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;
    @Column(name = "country_code", length = 2)
    private String countryCode;
    @Column(length = 500)
    private String remarks;
}
