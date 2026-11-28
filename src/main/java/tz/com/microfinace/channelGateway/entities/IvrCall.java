package tz.com.microfinace.channelGateway.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tz.com.microfinace.common.BaseEntity;

import java.time.LocalDateTime;
import java.util.UUID;

/** A voice call to the IVR (BP-72): the digits pressed so far, in USSD form ("1*1234*1"), and its outcome. */
@Entity
@Table(name = "ivr_calls", uniqueConstraints = @UniqueConstraint(name = "uk_ivr_call", columnNames = "session_id"))
@Getter
@Setter
@NoArgsConstructor
@tz.com.microfinace.audit.entities.NotAudited
public class IvrCall extends BaseEntity<UUID> {
    @Column(name = "session_id", nullable = false, length = 100)
    private String sessionId;
    @Column(name = "ivr_number", nullable = false, length = 30)
    private String ivrNumber;
    @Column(name = "caller_masked", length = 20)
    private String callerMasked;
    /** Digits entered so far, "*"-separated, without the PIN. */
    @Column(length = 200)
    private String inputs;
    @Column(name = "tenant_id")
    private UUID tenantId;
    /** The PIN, encrypted with the institution's key, kept only while the call lasts and wiped when it ends. */
    @Column(name = "pin_enc", length = 300)
    private String pinEnc;
    @Column(length = 30)
    private String outcome;
    @Column(name = "ended_at")
    private LocalDateTime endedAt;
}
