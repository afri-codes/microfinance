package tz.com.microfinace.fieldApp.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.UserAccessEvent;
import tz.com.microfinace.fieldApp.entities.FieldDevice;
import tz.com.microfinace.fieldApp.repositories.FieldDeviceRepository;

import java.util.EnumSet;

/**
 * Leaver (BP-04 4a step 4): when a staff account is locked or deleted, every field device bound to that person is
 * unbound at once and asked to wipe its offline data (BP-31 controls), without waiting for a supervisor.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LeaverDevices {
    private final FieldDeviceRepository deviceRepository;

    @EventListener
    @Transactional
    public void on(UserAccessEvent e) {
        if (e.type() != UserAccessEvent.Type.USER_ACCESS_REVOKED || e.tenantId() == null) return;
        for (FieldDevice d : deviceRepository.findByTenantIdAndUserId(e.tenantId(), e.userId())) {
            if (!EnumSet.of(FieldDevice.Status.PENDING, FieldDevice.Status.ACTIVE).contains(d.getStatus())) continue;
            d.setStatus(FieldDevice.Status.WIPE_PENDING);
            d.setWipeReason("Staff access removed (" + e.detail() + ")");
            deviceRepository.save(d);
            log.warn("FIELD_DEVICE_WIPE {} of leaver {}: {}", d.getDeviceId(), e.userId(), e.detail());
        }
    }
}
