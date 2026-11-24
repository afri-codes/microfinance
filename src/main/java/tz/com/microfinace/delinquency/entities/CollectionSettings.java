package tz.com.microfinace.delinquency.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * An institution's collections rules (BP-27, BP-28, FR-COL-04): contact hours and frequency caps (consumer protection),
 * promise grace, and who works each bucket. Bucket owners left empty go to the loan's officer.
 */
@Entity
@Table(name = "collection_settings", uniqueConstraints = @UniqueConstraint(name = "uq_collection_settings_tenant", columnNames = "tenant_id"))
@Getter
@Setter
@NoArgsConstructor
public class CollectionSettings extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** Calls and visits from this hour (local time). */
    @Column(name = "contact_from_hour", nullable = false)
    private int contactFromHour = 8;
    /** ... and before this hour. */
    @Column(name = "contact_to_hour", nullable = false)
    private int contactToHour = 18;
    @Column(name = "contact_on_sunday", nullable = false)
    private boolean contactOnSunday;
    @Column(name = "max_contacts_per_day", nullable = false)
    private int maxContactsPerDay = 2;
    @Column(name = "max_contacts_per_week", nullable = false)
    private int maxContactsPerWeek = 6;
    /** A promise is kept if paid by its date plus these days. */
    @Column(name = "promise_grace_days", nullable = false)
    private int promiseGraceDays = 1;
    /** Days a demand letter must wait after the previous one. */
    @Column(name = "letter_interval_days", nullable = false)
    private int letterIntervalDays = 7;
    /** Bucket -> comma-separated collector user ids. */
    @ElementCollection
    @CollectionTable(name = "collection_bucket_owners", joinColumns = @JoinColumn(name = "settings_id"))
    @MapKeyEnumerated(EnumType.STRING)
    @MapKeyColumn(name = "bucket", length = 20)
    @Column(name = "user_ids", length = 2000)
    private Map<Bucket, String> bucketOwners = new HashMap<>();
}
