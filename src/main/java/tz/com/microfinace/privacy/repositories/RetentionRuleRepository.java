package tz.com.microfinace.privacy.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.privacy.entities.RecordType;
import tz.com.microfinace.privacy.entities.RetentionRule;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RetentionRuleRepository extends JpaRepository<RetentionRule, UUID> {
    Optional<RetentionRule> findByTenantIdAndRecordType(UUID tenantId, RecordType type);

    List<RetentionRule> findByTenantId(UUID tenantId);
}
