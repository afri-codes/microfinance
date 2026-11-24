package tz.com.microfinace.delinquency.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.delinquency.entities.CollectionAction;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface CollectionActionRepository extends JpaRepository<CollectionAction, UUID> {
    List<CollectionAction> findByCaseIdOrderByAt(UUID caseId);

    long countByCaseIdAndTypeInAndAtAfter(UUID caseId, Collection<CollectionAction.Type> types, LocalDateTime since);
}
