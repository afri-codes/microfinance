package tz.com.microfinace.openBanking.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.openBanking.entities.ObToken;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ObTokenRepository extends JpaRepository<ObToken, UUID> {
    Optional<ObToken> findByTokenHash(String tokenHash);

    List<ObToken> findByConsentIdAndRevokedAtIsNull(UUID consentId);
}
