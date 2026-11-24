package tz.com.microfinace.cash.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import tz.com.microfinace.cash.entities.CashDenomination;

import java.util.List;
import java.util.UUID;

public interface CashDenominationRepository extends JpaRepository<CashDenomination, UUID> {
    List<CashDenomination> findByTenantIdAndCurrencyOrderByValueDesc(UUID tenantId, String currency);

    void deleteByTenantIdAndCurrency(UUID tenantId, String currency);
}
