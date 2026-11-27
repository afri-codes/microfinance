package tz.com.microfinace.auth.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tz.com.microfinace.auth.entities.PasskeyChallenge;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

public interface PasskeyChallengeRepository extends JpaRepository<PasskeyChallenge, UUID> {
    Optional<PasskeyChallenge> findFirstByUserIdAndPurposeOrderByCreatedAtDesc(UUID userId, String purpose);

    @Modifying
    @Query("delete from PasskeyChallenge c where c.userId = :u and c.purpose = :p")
    void deleteFor(@Param("u") UUID userId, @Param("p") String purpose);

    @Modifying
    @Query("delete from PasskeyChallenge c where c.expiresAt < :t")
    int deleteExpired(@Param("t") LocalDateTime before);
}
