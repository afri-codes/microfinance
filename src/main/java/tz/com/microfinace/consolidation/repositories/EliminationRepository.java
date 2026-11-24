package tz.com.microfinace.consolidation.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.consolidation.entities.Elimination;

import java.util.List;
import java.util.UUID;

public interface EliminationRepository extends JpaRepository<Elimination, UUID> {
    List<Elimination> findByCloseIdOrderByCreatedAt(UUID closeId);

    void deleteByCloseId(UUID closeId);
}
