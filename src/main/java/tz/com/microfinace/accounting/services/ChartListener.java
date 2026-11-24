package tz.com.microfinace.accounting.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import tz.com.microfinace.tenant.services.TenantLifecycleEvent;

/** Loads the default chart of accounts for a newly activated institution, after the activation has committed. */
@Component
@RequiredArgsConstructor
public class ChartListener {
    private final ChartService chartService;

    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onTenantEvent(TenantLifecycleEvent event) {
        if (event.type() == TenantLifecycleEvent.Type.ACTIVATED) {
            chartService.ensureDefaultChart(event.tenantId(), event.actorId());
        }
    }
}
