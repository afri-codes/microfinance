package tz.com.microfinace.auth.users.repositories;

import afristudio.users.entities.LoginAttempt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface LoginAttemptRepository extends JpaRepository<LoginAttempt,Long> {
    Optional<LoginAttempt> findFirstByUserNameOrderByIdDesc(String username);

    void deleteByUserName(String username);
}
