package tz.com.microfinace.fxReference.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.fxReference.entities.FxQuote;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface FxQuoteRepository extends JpaRepository<FxQuote, UUID> {
    List<FxQuote> findByRateDateAndCurrencyAndQuoteCurrency(LocalDate date, String currency, String quoteCurrency);
}
