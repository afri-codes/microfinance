package tz.com.microfinace.opsGovernance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.opsGovernance.entities.TrustDocument;

import java.util.UUID;

public interface TrustDocumentRepository extends JpaRepository<TrustDocument, UUID> {
    java.util.List<TrustDocument> findByPublishedTrueOrderByType();

    java.util.List<TrustDocument> findAllByOrderByTypeAscCreatedAtDesc();
}
