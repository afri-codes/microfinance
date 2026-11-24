package tz.com.microfinace.creditLines.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.creditLines.entities.LineReview;

import java.util.List;
import java.util.UUID;

public interface LineReviewRepository extends JpaRepository<LineReview, UUID> {
    List<LineReview> findByLineIdOrderByCreatedAt(UUID lineId);
}
