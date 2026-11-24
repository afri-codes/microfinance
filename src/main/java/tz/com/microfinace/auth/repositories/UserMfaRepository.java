package tz.com.microfinace.auth.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.auth.entities.UserMfa;

import java.util.Optional;
import java.util.UUID;

public interface UserMfaRepository extends JpaRepository<UserMfa, UUID> {
    Optional<UserMfa> findByUserId(UUID userId);
}
