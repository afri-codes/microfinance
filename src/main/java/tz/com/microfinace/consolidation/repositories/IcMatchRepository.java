package tz.com.microfinace.consolidation.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.consolidation.entities.IcMatch;

import java.util.List;
import java.util.UUID;

public interface IcMatchRepository extends JpaRepository<IcMatch, UUID> {
    List<IcMatch> findByCloseIdOrderByCreatedAt(UUID closeId);

    void deleteByCloseId(UUID closeId);
}
