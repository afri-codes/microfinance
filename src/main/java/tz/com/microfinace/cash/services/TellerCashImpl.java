package tz.com.microfinace.cash.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tz.com.microfinace.cash.entities.*;
import tz.com.microfinace.cash.repositories.CashMovementRepository;
import tz.com.microfinace.cash.repositories.TillRepository;
import tz.com.microfinace.cash.repositories.TillSessionRepository;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TellerCashImpl implements TellerCash {
    private final TillRepository tillRepository;
    private final TillSessionRepository sessionRepository;
    private final CashMovementRepository movementRepository;
    private final CashBook book;

    @Override
    public Optional<TillUse> prepare(UUID tenantId, UUID tellerUserId, boolean cashIn, BigDecimal amount, String currency) {
        if (!tillRepository.existsByTenantIdAndStatus(tenantId, TillStatus.ACTIVE)) {
            return Optional.empty();
        }
        TillSession session = openSession(tenantId, tellerUserId, currency);
        Till till = tillRepository.findById(session.getTillId()).orElseThrow();
        BigDecimal cash = available(session);
        if (cashIn && till.getTillLimit() != null && cash.compareTo(till.getTillLimit()) > 0) {
            throw new AfriException("Your till holds more than its limit of " + till.getTillLimit().toPlainString()
                    + "; return the excess to the vault first", ResponseEnum.VALIDATION_ERROR);
        }
        if (!cashIn && cash.compareTo(amount) < 0) {
            throw new AfriException("Not enough cash in your till: " + cash.toPlainString() + " available", ResponseEnum.VALIDATION_ERROR);
        }
        return Optional.of(new TillUse(session.getId(), till.getId(), session.getBranchId(), book.settings(tenantId).getTillAccountCode()));
    }

    @Override
    public void record(UUID tenantId, TillUse use, boolean cashIn, BigDecimal amount, String reference, String narration, UUID actorId) {
        TillSession session = sessionRepository.findByIdAndTenantId(use.sessionId(), tenantId).orElseThrow();
        if (session.getStatus() != SessionStatus.OPEN) {
            throw new AfriException("The till session is no longer open", ResponseEnum.VALIDATION_ERROR);
        }
        CashMovement m = book.newMovement(tenantId, cashIn ? MovementType.CUSTOMER_IN : MovementType.CUSTOMER_OUT, amount, session.getCurrency(),
                session.getBranchId(), MovementStatus.POSTED, reference, narration, actorId);
        m.setTillSessionId(session.getId());
        movementRepository.save(m);
        if (cashIn) {
            session.setCashIn(session.getCashIn().add(amount));
        } else {
            session.setCashOut(session.getCashOut().add(amount));
        }
        sessionRepository.save(session);
    }

    @Override
    public void reverse(UUID tenantId, String reference, UUID actorId) {
        List<CashMovement> movements = movementRepository.findByTenantIdAndReference(tenantId, reference).stream()
                .filter(m -> m.getStatus() == MovementStatus.POSTED
                        && (m.getType() == MovementType.CUSTOMER_IN || m.getType() == MovementType.CUSTOMER_OUT)).toList();
        for (CashMovement m : movements) {
            TillSession session = sessionRepository.findById(m.getTillSessionId()).orElseThrow();
            if (session.getStatus() != SessionStatus.OPEN) {
                throw new AfriException("The cash was handled in a till session that is already counted or closed; correct it with a manual journal",
                        ResponseEnum.VALIDATION_ERROR);
            }
            if (m.getType() == MovementType.CUSTOMER_IN) {
                if (available(session).compareTo(m.getAmount()) < 0) {
                    throw new AfriException("The till no longer holds the cash to give back", ResponseEnum.VALIDATION_ERROR);
                }
                session.setCashIn(session.getCashIn().subtract(m.getAmount()));
            } else {
                session.setCashOut(session.getCashOut().subtract(m.getAmount()));
            }
            m.setStatus(MovementStatus.REVERSED);
            movementRepository.save(m);
            sessionRepository.save(session);
        }
    }

    @Override
    public boolean aboveTransactionLimit(UUID tenantId, UUID tellerUserId, BigDecimal amount, String currency) {
        return tillRepository.findByTenantIdAndTellerUserIdAndStatus(tenantId, tellerUserId, TillStatus.ACTIVE).stream()
                .filter(t -> currency == null || currency.equals(t.getCurrency()))
                .anyMatch(t -> t.getTransactionLimit() != null && amount.compareTo(t.getTransactionLimit()) > 0);
    }

    /** A teller may hold a till per currency (E-22, E-30): the cash goes through the session in the transaction's currency. */
    private TillSession openSession(UUID tenantId, UUID tellerUserId, String currency) {
        List<TillSession> open = sessionRepository.findByTenantIdAndTellerUserIdAndStatus(tenantId, tellerUserId, SessionStatus.OPEN);
        return open.stream().filter(s -> s.getCurrency().equals(currency)).findFirst().orElseThrow(() -> new AfriException(open.isEmpty()
                ? "Open your till first: cash goes through the teller's till"
                : "Open your " + currency + " till first: your open till holds " + open.get(0).getCurrency(), ResponseEnum.VALIDATION_ERROR));
    }

    /** Cash in the till less returns to the vault that wait for confirmation. */
    BigDecimal available(TillSession session) {
        BigDecimal pendingReturns = movementRepository.findByTillSessionIdOrderByCreatedAt(session.getId()).stream()
                .filter(m -> m.getType() == MovementType.RETURN && m.getStatus() == MovementStatus.PENDING)
                .map(CashMovement::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return session.expectedBalance().subtract(pendingReturns);
    }
}
