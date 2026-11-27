package tz.com.microfinace.privacy.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.privacy.entities.ResidencyAttestation;

import java.util.List;
import java.util.UUID;

public interface ResidencyAttestationRepository extends JpaRepository<ResidencyAttestation, UUID> {
    boolean existsByTenantIdAndQuarter(UUID tenantId, String quarter);

    List<ResidencyAttestation> findByTenantIdOrderByQuarterDesc(UUID tenantId);
}
