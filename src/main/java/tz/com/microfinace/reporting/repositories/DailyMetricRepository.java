package tz.com.microfinace.reporting.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tz.com.microfinace.reporting.entities.DailyMetric;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface DailyMetricRepository extends JpaRepository<DailyMetric, UUID> {
    @Modifying
    @Query("delete from DailyMetric m where m.tenantId = :t and m.businessDate = :d")
    int deleteDay(@Param("t") UUID tenantId, @Param("d") LocalDate date);

    List<DailyMetric> findByTenantIdAndMetricAndBusinessDateBetweenOrderByBusinessDate(UUID tenantId, String metric, LocalDate from, LocalDate to);
}
