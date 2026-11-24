package tz.com.microfinace.remittances.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.remittances.entities.Remittance;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RemittanceRepository extends JpaRepository<Remittance, UUID> {
    Optional<Remittance> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<Remittance> findByPartnerIdAndDirectionAndReference(UUID partnerId, Remittance.Direction direction, String reference);

    boolean existsByTenantIdAndRemittanceNo(UUID tenantId, String remittanceNo);

    long countByPartnerIdAndDirectionAndR16CompleteFalseAndCreatedAtAfter(UUID partnerId, Remittance.Direction direction, LocalDateTime after);

    List<Remittance> findTop200ByTenantIdAndStatusInOrderByCreatedAtDesc(UUID tenantId, Collection<Remittance.Status> statuses);

    List<Remittance> findByTenantIdAndStatusIn(UUID tenantId, Collection<Remittance.Status> statuses);

    List<Remittance> findByTenantIdAndPartnerId(UUID tenantId, UUID partnerId);

    List<Remittance> findByTenantId(UUID tenantId);
}
