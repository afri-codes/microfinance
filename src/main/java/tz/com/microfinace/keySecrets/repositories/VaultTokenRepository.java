package tz.com.microfinace.keySecrets.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.keySecrets.entities.VaultToken;

import java.util.Optional;
import java.util.UUID;

public interface VaultTokenRepository extends JpaRepository<VaultToken, UUID> {
    Optional<VaultToken> findByToken(String token);

    Optional<VaultToken> findByTenantIdAndKindAndValueIndex(UUID tenantId, VaultToken.Kind kind, String valueIndex);
}
