package tz.com.microfinace.groups.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.groups.entities.VslaEntry;

import java.util.List;
import java.util.UUID;

public interface VslaEntryRepository extends JpaRepository<VslaEntry, UUID> {
    List<VslaEntry> findByCycleIdOrderByCreatedAt(UUID cycleId);
}
