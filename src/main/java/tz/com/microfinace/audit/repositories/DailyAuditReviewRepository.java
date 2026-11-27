package tz.com.microfinace.audit.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.audit.entities.DailyAuditReview;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DailyAuditReviewRepository extends JpaRepository<DailyAuditReview, UUID> {
    Optional<DailyAuditReview> findByTenantIdAndReviewDate(UUID tenantId, LocalDate reviewDate);

    List<DailyAuditReview> findByTenantIdAndReviewDateBetweenOrderByReviewDate(UUID tenantId, LocalDate from, LocalDate to);
}
