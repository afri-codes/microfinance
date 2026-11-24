package tz.com.microfinace.eod.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import tz.com.microfinace.eod.entities.ParSnapshot;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ParSnapshotRepository extends JpaRepository<ParSnapshot, UUID> {
    List<ParSnapshot> findByTenantIdAndSnapshotDate(UUID tenantId, LocalDate snapshotDate);

    @Modifying
    @Query("delete from ParSnapshot p where p.tenantId = :tenantId and p.snapshotDate = :date")
    void deleteSnapshot(@Param("tenantId") UUID tenantId, @Param("date") LocalDate date);

    @Query("select max(p.snapshotDate) from ParSnapshot p where p.tenantId = :tenantId")
    LocalDate latestDate(@Param("tenantId") UUID tenantId);
}
