package tz.com.microfinace.auth.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.auth.entities.AccessReviewItem;

import java.util.List;
import java.util.UUID;

public interface AccessReviewItemRepository extends JpaRepository<AccessReviewItem, UUID> {
    List<AccessReviewItem> findByReviewIdOrderByUserName(UUID reviewId);

    List<AccessReviewItem> findByReviewIdAndDecision(UUID reviewId, AccessReviewItem.Decision decision);
}
