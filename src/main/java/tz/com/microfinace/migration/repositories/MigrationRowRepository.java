package tz.com.microfinace.migration.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tz.com.microfinace.migration.entities.MigrationKind;
import tz.com.microfinace.migration.entities.MigrationRow;
import tz.com.microfinace.migration.entities.RowStatus;

import java.util.List;
import java.util.UUID;

public interface MigrationRowRepository extends JpaRepository<MigrationRow, UUID> {
    List<MigrationRow> findByBatchIdOrderByKindAscRowNoAsc(UUID batchId);

    @Query("select r from MigrationRow r where r.batchId = :batchId and (:kind is null or r.kind = :kind)"
            + " and (:status is null or r.status = :status) order by r.kind, r.rowNo")
    Page<MigrationRow> search(@Param("batchId") UUID batchId, @Param("kind") MigrationKind kind, @Param("status") RowStatus status, Pageable pageable);

    long countByBatchIdAndKind(UUID batchId, MigrationKind kind);

    @Query("select coalesce(max(r.rowNo), 0) from MigrationRow r where r.batchId = :batchId and r.kind = :kind")
    int lastRowNo(@Param("batchId") UUID batchId, @Param("kind") MigrationKind kind);

    @Modifying
    @Query("delete from MigrationRow r where r.batchId = :batchId and r.kind = :kind")
    void deleteKind(@Param("batchId") UUID batchId, @Param("kind") MigrationKind kind);
}
