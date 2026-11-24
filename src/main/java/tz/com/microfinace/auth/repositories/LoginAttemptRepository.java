package tz.com.microfinace.auth.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.auth.entities.LoginAttempt;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface LoginAttemptRepository extends JpaRepository<LoginAttempt, UUID> {
    Optional<LoginAttempt> findFirstByUserNameOrderByCreatedAtDesc(String userName);

    @Modifying
    void deleteByUserName(String userName);
}
