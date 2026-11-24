package tz.com.microfinace.cash.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.accounting.services.PeriodCloseCheck;
import tz.com.microfinace.cash.entities.MovementStatus;
import tz.com.microfinace.cash.entities.SessionStatus;
import tz.com.microfinace.cash.repositories.CashMovementRepository;
import tz.com.microfinace.cash.repositories.TillSessionRepository;

import java.time.YearMonth;
import java.util.EnumSet;
import java.util.Optional;
import java.util.UUID;

/** A month is not closed while tills of that month are still open or cash is still on its way between branches. */
@Component
@RequiredArgsConstructor
public class CashPeriodCloseCheck implements PeriodCloseCheck {
    private final TillSessionRepository sessionRepository;
    private final CashMovementRepository movementRepository;

    @Override
    public Optional<String> blockingReason(UUID tenantId, YearMonth period) {
        long tills = sessionRepository.findByTenantIdAndStatusInOrderByBusinessDate(tenantId, EnumSet.of(SessionStatus.OPEN, SessionStatus.COUNTED))
                .stream().filter(s -> !YearMonth.from(s.getBusinessDate()).isAfter(period)).count();
        long transfers = movementRepository.findByTenantIdAndStatusInOrderByCreatedAt(tenantId, EnumSet.of(MovementStatus.IN_TRANSIT))
                .stream().filter(m -> !YearMonth.from(m.getBusinessDate()).isAfter(period)).count();
        if (tills == 0 && transfers == 0) return Optional.empty();
        return Optional.of((tills > 0 ? tills + " till session(s) are not closed" : "")
                + (tills > 0 && transfers > 0 ? "; " : "") + (transfers > 0 ? transfers + " cash transfer(s) have not been received" : ""));
    }
}
