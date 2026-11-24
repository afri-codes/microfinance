package tz.com.microfinace.opsGovernance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.opsGovernance.entities.Release;

import java.util.UUID;

public interface ReleaseRepository extends JpaRepository<Release, UUID> {
    java.util.Optional<Release> findByVersion(String version);

    java.util.List<Release> findTop50ByOrderByCreatedAtDesc();

    java.util.List<Release> findByNotesPublishedTrueOrderByDeployedAtDesc();

    java.util.List<Release> findByStatusInAndDeployedAtAfter(java.util.Collection<Release.Status> statuses, java.time.LocalDateTime since);
}
