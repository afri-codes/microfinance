package tz.com.microfinace.documentGeneration.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.documentGeneration.entities.SigningKey;

import java.util.Optional;
import java.util.UUID;

public interface SigningKeyRepository extends JpaRepository<SigningKey, UUID> {
    Optional<SigningKey> findFirstByTenantIdAndStatusOrderByCreatedAtDesc(UUID tenantId, SigningKey.Status status);
}
