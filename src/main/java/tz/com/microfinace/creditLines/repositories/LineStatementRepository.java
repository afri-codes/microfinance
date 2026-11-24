package tz.com.microfinace.creditLines.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.creditLines.entities.LineStatement;

import java.util.List;
import java.util.UUID;

public interface LineStatementRepository extends JpaRepository<LineStatement, UUID> {
    List<LineStatement> findByLineIdOrderByStatementDate(UUID lineId);

    boolean existsByLineIdAndStatementDate(UUID lineId, java.time.LocalDate date);
}
