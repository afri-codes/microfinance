package tz.com.microfinace.fraud.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.fraud.entities.FraudAlert;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

/**
 * Signals the other packages report as they happen (BP-39 payment fraud): a callback whose signature does not verify.
 * One alert per source and hour, counting occurrences, so a flood of fake callbacks is one alert, not a table of them.
 */
@Service
@RequiredArgsConstructor
public class FraudSignals {
    private final FraudAlerts alerts;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void callbackRejected(UUID tenantId, String source, String detail) {
        LocalDateTime hour = LocalDateTime.now().truncatedTo(ChronoUnit.HOURS);
        alerts.raise(new FraudAlerts.Signal(tenantId, FraudAlert.Type.PAYMENT, "CALLBACK_SIGNATURE_INVALID", FraudAlert.Subject.PAYMENT, null, source, 60,
                "A " + source + " callback with an invalid signature was refused (fake callback?)", Map.of("source", source, "detail", String.valueOf(detail), "hour", hour.toString()),
                "CALLBACK_SIGNATURE_INVALID:" + source + ":" + hour));
    }
}
