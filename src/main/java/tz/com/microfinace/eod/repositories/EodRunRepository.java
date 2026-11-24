package tz.com.microfinace.eod.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.eod.entities.EodRun;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface EodRunRepository extends JpaRepository<EodRun, UUID> {
    Optional<EodRun> findByTenantIdAndBusinessDate(UUID tenantId, LocalDate businessDate);

    Optional<EodRun> findByIdAndTenantId(UUID id, UUID tenantId);

    List<EodRun> findTop30ByTenantIdOrderByBusinessDateDesc(UUID tenantId);
}
