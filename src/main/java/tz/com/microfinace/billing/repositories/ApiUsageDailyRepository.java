package tz.com.microfinace.billing.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tz.com.microfinace.billing.entities.ApiUsageDaily;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApiUsageDailyRepository extends JpaRepository<ApiUsageDaily, UUID> {
    Optional<ApiUsageDaily> findByTenantIdAndUsageDate(UUID tenantId, LocalDate day);

    List<ApiUsageDaily> findByTenantIdAndUsageDateBetween(UUID tenantId, LocalDate from, LocalDate to);

    @Query("select coalesce(sum(u.calls), 0) from ApiUsageDaily u where u.tenantId = :t and u.usageDate between :f and :e")
    long total(@Param("t") UUID tenantId, @Param("f") LocalDate from, @Param("e") LocalDate to);
}
