package tz.com.microfinace.openBanking.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.openBanking.entities.ApiDeprecation;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApiDeprecationRepository extends JpaRepository<ApiDeprecation, UUID> {
    List<ApiDeprecation> findAllByOrderBySunsetOn();
}
