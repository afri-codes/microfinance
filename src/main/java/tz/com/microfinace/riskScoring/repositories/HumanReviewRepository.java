package tz.com.microfinace.riskScoring.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.riskScoring.entities.HumanReview;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface HumanReviewRepository extends JpaRepository<HumanReview, UUID> {
    Optional<HumanReview> findByIdAndTenantId(UUID id, UUID tenantId);

    List<HumanReview> findByTenantIdAndStatusOrderByCreatedAt(UUID tenantId, HumanReview.Status status);

    boolean existsByAssessmentIdAndStatus(UUID assessmentId, HumanReview.Status status);
}
