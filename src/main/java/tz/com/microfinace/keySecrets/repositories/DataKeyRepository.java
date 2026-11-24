package tz.com.microfinace.keySecrets.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.keySecrets.entities.DataKey;
import tz.com.microfinace.keySecrets.entities.KeyPurpose;
import tz.com.microfinace.keySecrets.entities.KeyStatus;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DataKeyRepository extends JpaRepository<DataKey, UUID> {
    Optional<DataKey> findFirstByScopeKeyAndPurposeAndStatus(String scopeKey, KeyPurpose purpose, KeyStatus status);

    List<DataKey> findByScopeKeyOrderByPurposeAscKeyVersionDesc(String scopeKey);

    List<DataKey> findByStatusAndRotateByBefore(KeyStatus status, LocalDate date);


    List<DataKey> findAllByOrderByScopeKeyAscPurposeAscKeyVersionDesc();
}
