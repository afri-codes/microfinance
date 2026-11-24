package tz.com.microfinace.savings.services;

import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import tz.com.microfinace.compliance.services.AmlHoldDecided;

/** Posts or refuses a withdrawal held by AML monitoring once compliance decides (BP-61 step 5). */
@Component
@RequiredArgsConstructor
public class AmlHoldListener {
    private final SavingsServiceImpl savingsService;

    @EventListener
    public void on(AmlHoldDecided e) {
        savingsService.settleHeld(e.tenantId(), e.reference(), e.released(), e.actorId());
    }
}
