package tz.com.microfinace.selfService.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** A one-time code sent to a customer's phone for sign-in or PIN reset; the code is kept only as a hash. */
@Getter
@Setter
@Entity
@Table(name = "customer_otps")
public class CustomerOtp extends BaseEntity<UUID> {
    public enum Purpose { SIGN_IN, PIN_RESET }

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    /** Empty when the phone matched no customer: the answer looks the same, but nothing can be verified. */
    @Column(name = "customer_id")
    private UUID customerId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Purpose purpose;
    @Column(name = "code_hash", length = 64)
    private String codeHash;
    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;
    @Column(nullable = false)
    private int attempts;
    @Column(name = "used_at")
    private LocalDateTime usedAt;
    @Column(name = "phone_masked", length = 20)
    private String phoneMasked;
}
