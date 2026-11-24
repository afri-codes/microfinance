package tz.com.microfinace.auth.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.auth.entities.AccessReview;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccessReviewRepository extends JpaRepository<AccessReview, UUID> {
    Optional<AccessReview> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndReviewNo(UUID tenantId, String reviewNo);

    boolean existsByTenantIdAndStatus(UUID tenantId, AccessReview.Status status);

    List<AccessReview> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    List<AccessReview> findByStatusAndDueOnBefore(AccessReview.Status status, LocalDate date);
}
