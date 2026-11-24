package tz.com.microfinace.integration.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** A month's credit data submission to the bureau (BP-26: "credit bureau updated"): what was sent and what the bureau said. */
@Entity
@Table(name = "bureau_submissions", indexes = @Index(name = "ix_bureau_submissions_period", columnList = "tenant_id, period"))
@Getter
@Setter
@NoArgsConstructor
public class BureauSubmission extends BaseEntity<UUID> {
    public enum Status { SENT, FAILED, NOT_CONFIGURED }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** yyyy-MM */
    @Column(nullable = false, length = 7)
    private String period;
    @Column(length = 60)
    private String provider;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;
    @Column(nullable = false)
    private Integer records;
    private Integer accepted;
    /** accountNo: reason; one per line. */
    @Column(columnDefinition = "text")
    private String rejected;
    @Column(length = 100)
    private String reference;
    @Column(length = 500)
    private String error;
}
