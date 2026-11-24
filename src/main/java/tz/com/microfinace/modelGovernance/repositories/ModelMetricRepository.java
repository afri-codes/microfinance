package tz.com.microfinace.modelGovernance.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.modelGovernance.entities.ModelMetric;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ModelMetricRepository extends JpaRepository<ModelMetric, UUID> {
    Optional<ModelMetric> findByVersionIdAndMetricDate(UUID versionId, LocalDate metricDate);

    List<ModelMetric> findByModelIdAndMetricDateBetweenOrderByMetricDateDesc(UUID modelId, LocalDate from, LocalDate to);
}
