package tz.com.microfinace.keySecrets.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.keySecrets.entities.KeyOperation;

import java.util.List;
import java.util.UUID;

public interface KeyOperationRepository extends JpaRepository<KeyOperation, UUID> {
    List<KeyOperation> findByStatusOrderByCreatedAtDesc(KeyOperation.Status status);

    boolean existsByScopeKeyAndStatus(String scopeKey, KeyOperation.Status status);
}
