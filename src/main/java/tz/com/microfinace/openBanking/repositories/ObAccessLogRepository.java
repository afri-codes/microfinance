package tz.com.microfinace.openBanking.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.openBanking.entities.ObAccessLog;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ObAccessLogRepository extends JpaRepository<ObAccessLog, UUID> {
    long countByClientIdAndCreatedAtAfter(String clientId, LocalDateTime after);

    long countByClientIdAndStatusGreaterThanEqualAndCreatedAtAfter(String clientId, int status, LocalDateTime after);

    List<ObAccessLog> findTop50ByConsentIdOrderByCreatedAtDesc(UUID consentId);
}
