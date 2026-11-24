package tz.com.microfinace.documentGeneration.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.util.UUID;

/** A record that the key facts statement was delivered to the customer, how and in which language (BP-64 step 4). */
@Entity
@Table(name = "key_facts_deliveries", indexes = @Index(name = "ix_key_facts_deliveries_offer", columnList = "offer_id"))
@Getter
@Setter
@NoArgsConstructor
public class KeyFactsDelivery extends BaseEntity<UUID> {
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "offer_id", nullable = false)
    private UUID offerId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DeliveryChannel channel;
    @Column(nullable = false, length = 5)
    private String language;
    /** The recording played (AUDIO_RECORDING). */
    @Column(name = "audio_file_id")
    private UUID audioFileId;
    /** SHA-256 of the script that was read or sent, so it can be matched to the statement. */
    @Column(name = "script_sha256", length = 64)
    private String scriptSha256;
    @Column(length = 500)
    private String note;
}
