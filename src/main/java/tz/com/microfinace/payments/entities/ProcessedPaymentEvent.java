package tz.com.microfinace.payments.entities;

import tz.com.microfinace.audit.entities.NotAudited;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** payment-service result events already applied (delivery is at-least-once). */
@NotAudited
@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "processed_payment_events")
public class ProcessedPaymentEvent {
    @Id
    @Column(name = "event_id", length = 64)
    private String eventId;
    @Column(name = "processed_at", nullable = false)
    private LocalDateTime processedAt;
}
