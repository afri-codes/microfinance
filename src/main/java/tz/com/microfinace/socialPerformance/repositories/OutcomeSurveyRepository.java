package tz.com.microfinace.socialPerformance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.socialPerformance.entities.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OutcomeSurveyRepository extends JpaRepository<OutcomeSurvey, UUID> {
    List<OutcomeSurvey> findByTenantIdAndAnsweredOnBetween(UUID tenantId, java.time.LocalDate from, java.time.LocalDate to);
}
