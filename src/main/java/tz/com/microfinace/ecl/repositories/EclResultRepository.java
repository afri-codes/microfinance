package tz.com.microfinace.ecl.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tz.com.microfinace.ecl.entities.EclResult;

import java.util.List;
import java.util.UUID;

public interface EclResultRepository extends JpaRepository<EclResult, UUID> {
    List<EclResult> findByRunId(UUID runId);

    @Query("select r from EclResult r where r.runId = :run and (:stage is null or r.stage = :stage)"
            + " and (:branch is null or r.branchId = :branch) order by r.ecl desc, r.loanNo")
    Page<EclResult> search(@Param("run") UUID runId, @Param("stage") Integer stage, @Param("branch") UUID branchId, Pageable pageable);
}
