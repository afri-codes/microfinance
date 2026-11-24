package tz.com.microfinace.channelGateway.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.channelGateway.entities.UssdSession;

import java.util.Optional;
import java.util.UUID;

public interface UssdSessionRepository extends JpaRepository<UssdSession, UUID> {
    Optional<UssdSession> findByTenantIdAndSessionId(UUID tenantId, String sessionId);
}
