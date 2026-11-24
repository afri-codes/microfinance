package tz.com.microfinace.notification.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.notification.entities.InboundMessage;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InboundMessageRepository extends JpaRepository<InboundMessage, UUID> {
    Optional<InboundMessage> findByTenantIdAndProviderMessageId(UUID tenantId, String providerMessageId);

    Optional<InboundMessage> findByIdAndTenantId(UUID id, UUID tenantId);

    List<InboundMessage> findTop200ByTenantIdAndStatusOrderByCreatedAtDesc(UUID tenantId, InboundMessage.Status status);
}
