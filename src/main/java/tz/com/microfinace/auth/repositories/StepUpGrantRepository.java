package tz.com.microfinace.auth.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.auth.entities.StepUpGrant;

import java.util.Optional;
import java.util.UUID;

public interface StepUpGrantRepository extends JpaRepository<StepUpGrant, UUID> {
    Optional<StepUpGrant> findByTokenHash(String tokenHash);
}
