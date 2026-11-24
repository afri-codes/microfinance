package tz.com.microfinace.fieldApp.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

/** A planned stop: a customer with money due or a collections case, or a group meeting. */
@Embeddable
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class RouteStop {
    @Column(name = "customer_id")
    private UUID customerId;
    @Column(name = "group_id")
    private UUID groupId;
    @Column(nullable = false, length = 30)
    private String purpose;
    @Column(length = 200)
    private String label;
    @Column(name = "amount_due", precision = 19, scale = 2)
    private BigDecimal amountDue;
    @Column(nullable = false)
    private boolean visited;
}
