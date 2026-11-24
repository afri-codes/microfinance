package tz.com.microfinace.kyc.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.kyc.entities.KycProfile;
import tz.com.microfinace.kyc.entities.KycStatus;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface KycProfileRepository extends JpaRepository<KycProfile, UUID> {
    Optional<KycProfile> findByTenantIdAndCustomerId(UUID tenantId, UUID customerId);

    Page<KycProfile> findByTenantId(UUID tenantId, Pageable pageable);

    Page<KycProfile> findByTenantIdAndStatus(UUID tenantId, KycStatus status, Pageable pageable);

    /** All institutions: approved profiles whose review date is on or before the given day (BP-09). */
    List<KycProfile> findByStatusAndNextReviewDateLessThanEqual(KycStatus status, LocalDate date);

    /** All institutions: approved or review-due profiles holding an accepted document that has expired. */
    @Query("select distinct p from KycProfile p join p.documents d where p.status in :statuses"
            + " and d.status = 'ACCEPTED' and d.expiryDate is not null and d.expiryDate < :today")
    List<KycProfile> findWithExpiredDocuments(@Param("statuses") List<KycStatus> statuses, @Param("today") LocalDate today);
}
