package tz.com.microfinace.valueChain.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.valueChain.entities.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VcAgreementRepository extends JpaRepository<VcAgreement, UUID> {
    Optional<VcAgreement> findByIdAndTenantId(UUID id, UUID tenantId);
    List<VcAgreement> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);
    boolean existsByTenantIdAndAgreementNo(UUID tenantId, String no);
}
