package tz.com.microfinace.compliance.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDate;
import java.util.UUID;

/** A customer under enhanced monitoring after a case (BP-38 step 7): their transactions score higher until the end date. */
@Entity
@Table(name = "aml_monitored_customers", indexes = @Index(name = "ix_aml_monitored_customer", columnList = "tenant_id, customer_id"))
@Getter
@Setter
@NoArgsConstructor
public class MonitoredCustomer extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Column(name = "case_id", nullable = false)
    private UUID caseId;
    @Column(name = "until_date", nullable = false)
    private LocalDate until;
}
