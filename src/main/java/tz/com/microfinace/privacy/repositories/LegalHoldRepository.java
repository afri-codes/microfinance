package tz.com.microfinace.privacy.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tz.com.microfinace.privacy.entities.LegalHold;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LegalHoldRepository extends JpaRepository<LegalHold, UUID> {
    Optional<LegalHold> findByIdAndTenantId(UUID id, UUID tenantId);

    List<LegalHold> findByTenantIdAndReleasedAtIsNullOrderByCreatedAtDesc(UUID tenantId);

    /** An active hold on this customer or on the whole institution. */
    @Query("select count(h) > 0 from LegalHold h where h.tenantId = :t and h.releasedAt is null"
            + " and (h.scopeType = tz.com.microfinace.privacy.entities.LegalHold.Scope.TENANT or h.scopeId = :c)")
    boolean held(@Param("t") UUID tenantId, @Param("c") UUID customerId);

    List<LegalHold> findByReleasedAtIsNullAndReviewByBefore(LocalDate date);
}
