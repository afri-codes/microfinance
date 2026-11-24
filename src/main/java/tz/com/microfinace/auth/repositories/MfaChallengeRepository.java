package tz.com.microfinace.auth.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tz.com.microfinace.auth.entities.MfaChallenge;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

public interface MfaChallengeRepository extends JpaRepository<MfaChallenge, UUID> {
    Optional<MfaChallenge> findByTokenHash(String tokenHash);

    /** A new sign-in replaces the user's earlier open challenges. */
    @Modifying
    @Query("delete from MfaChallenge c where c.userId = :userId and c.usedAt is null")
    void deleteOpenFor(@Param("userId") UUID userId);

    @Modifying
    @Query("delete from MfaChallenge c where c.expiresAt < :before")
    int deleteExpired(@Param("before") LocalDateTime before);
}
