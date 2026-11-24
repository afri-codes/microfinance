package tz.com.microfinace.valueChain.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.valueChain.entities.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VcRemittanceRepository extends JpaRepository<VcRemittance, UUID> {
    Optional<VcRemittance> findByIdAndTenantId(UUID id, UUID tenantId);
    List<VcRemittance> findByAgreementIdOrderByCreatedAt(UUID agreementId);
    boolean existsByTenantIdAndReference(UUID tenantId, String reference);
}
