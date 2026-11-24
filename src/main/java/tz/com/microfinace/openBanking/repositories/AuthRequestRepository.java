package tz.com.microfinace.openBanking.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.openBanking.entities.AuthRequest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AuthRequestRepository extends JpaRepository<AuthRequest, UUID> {
    Optional<AuthRequest> findByRequestUri(String requestUri);

    Optional<AuthRequest> findByCodeHash(String codeHash);
}
