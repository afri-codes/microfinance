package tz.com.microfinace.creditLines.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.creditLines.entities.LineTransaction;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LineTransactionRepository extends JpaRepository<LineTransaction, UUID> {
    Optional<LineTransaction> findByLineIdAndReference(UUID lineId, String reference);

    List<LineTransaction> findByLineIdOrderByCreatedAt(UUID lineId);
}
