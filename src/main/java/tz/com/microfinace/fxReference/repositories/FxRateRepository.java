package tz.com.microfinace.fxReference.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.fxReference.entities.FxRate;
import tz.com.microfinace.fxReference.entities.RateStatus;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FxRateRepository extends JpaRepository<FxRate, UUID> {
    Optional<FxRate> findFirstByCurrencyAndQuoteCurrencyAndStatusAndRateDateLessThanEqualOrderByRateDateDescCreatedAtDesc(
            String currency, String quoteCurrency, RateStatus status, LocalDate date);

    List<FxRate> findByRateDateAndCurrencyAndQuoteCurrencyAndStatusIn(LocalDate date, String currency, String quoteCurrency, List<RateStatus> statuses);

    List<FxRate> findByRateDateOrderByCurrencyAscQuoteCurrencyAsc(LocalDate date);

    List<FxRate> findByStatusOrderByRateDateDesc(RateStatus status);
}
