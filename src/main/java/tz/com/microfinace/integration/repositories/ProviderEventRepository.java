package tz.com.microfinace.integration.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.integration.entities.ProviderEvent;

import java.util.List;
import java.util.UUID;

public interface ProviderEventRepository extends JpaRepository<ProviderEvent, UUID> {
    List<ProviderEvent> findTop100ByRouteIdOrderByCreatedAtDesc(UUID routeId);
}
