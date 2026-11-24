package tz.com.microfinace.channelGateway.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** A USSD short code and the institution it serves (API spec section 5); the aggregator's key is kept only as a hash. */
@Getter
@Setter
@Entity
@Table(name = "ussd_service_codes", uniqueConstraints = @UniqueConstraint(name = "uq_ussd_service_code", columnNames = "service_code"))
public class UssdServiceCode extends BaseEntity<UUID> {
    @Column(name = "service_code", nullable = false, length = 30)
    private String serviceCode;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "key_hash", nullable = false, length = 64)
    private String keyHash;
    @Column(nullable = false)
    private boolean active = true;
}
