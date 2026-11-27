package tz.com.microfinace.notification.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.notification.entities.CustomerDevice;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CustomerDeviceRepository extends JpaRepository<CustomerDevice, UUID> {
    List<CustomerDevice> findByTenantIdAndCustomerIdAndActiveTrue(UUID tenantId, UUID customerId);

    List<CustomerDevice> findByTenantIdAndCustomerIdOrderByLastSeenAtDesc(UUID tenantId, UUID customerId);

    Optional<CustomerDevice> findByPushToken(String token);
}
