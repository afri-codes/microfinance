package tz.com.microfinace.customer.entities;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** Every status change of a customer (FR-CUS-11). createdBy is the user who made it effective. */
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "customer_status_history", indexes = @Index(name = "idx_customer_status_history_customer", columnList = "customer_id"))
public class CustomerStatusHistory extends BaseEntity<UUID> {
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;
    @Enumerated(EnumType.STRING)
    @Column(name = "from_status")
    private CustomerStatus fromStatus;
    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false)
    private CustomerStatus toStatus;
    @Column(length = 500)
    private String reason;
}
