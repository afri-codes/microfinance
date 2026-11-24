package tz.com.microfinace.opsGovernance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.opsGovernance.entities.ResilienceTest;

import java.util.UUID;

public interface ResilienceTestRepository extends JpaRepository<ResilienceTest, UUID> {
    java.util.Optional<ResilienceTest> findFirstByTypeOrderByPerformedAtDesc(ResilienceTest.Type type);

    java.util.Optional<ResilienceTest> findFirstByTypeAndPassedTrueOrderByPerformedAtDesc(ResilienceTest.Type type);

    java.util.List<ResilienceTest> findTop100ByOrderByPerformedAtDesc();
}
