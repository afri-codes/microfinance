package tz.com.microfinace.fraud.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** How far the near-real-time scan of the audit trail has read (admin abuse, BP-39). */
@Entity
@Table(name = "fraud_scan_state")
@Getter
@Setter
@NoArgsConstructor
public class FraudScanState {
    @Id
    @Column(length = 40)
    private String name;
    @Column(name = "last_id", nullable = false)
    private long lastId;
}
