package tz.com.microfinace.fieldOps.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import tz.com.microfinace.tenant.services.TenantLifecycleEvent;

/** Gives a newly activated institution its head office, the root of its hierarchy, after the activation has committed. */
@Component
@RequiredArgsConstructor
public class HeadOfficeListener {
    private final OrgUnitService orgUnitService;

    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onTenantEvent(TenantLifecycleEvent event) {
        if (event.type() == TenantLifecycleEvent.Type.ACTIVATED) {
            orgUnitService.ensureHeadOffice(event.tenantId(), event.actorId());
        }
    }
}
