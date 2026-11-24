package tz.com.microfinace.cash.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cash.entities.*;
import tz.com.microfinace.cash.repositories.CashMovementRepository;
import tz.com.microfinace.cash.repositories.CashSettingsRepository;
import tz.com.microfinace.common.DocumentNumbers;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Movement records and their journals for the cash package. Callers own the transaction. */
@Component
@RequiredArgsConstructor
public class CashBook {
    static final CashSettings DEFAULTS = new CashSettings(null, "1110", "1120", "1130", "1150", "1310", "2430", false);

    private final CashSettingsRepository settingsRepository;
    private final CashMovementRepository movementRepository;
    private final PostingService postingService;

    public CashSettings settings(UUID tenantId) {
        return settingsRepository.findByTenantId(tenantId).orElse(DEFAULTS);
    }

    public CashMovement newMovement(UUID tenantId, MovementType type, BigDecimal amount, String currency, UUID branchId, MovementStatus status,
                                    String reference, String narration, UUID actorId) {
        CashMovement m = new CashMovement();
        m.setTenantId(tenantId);
        m.setMovementNo(DocumentNumbers.next("CM", no -> movementRepository.existsByTenantIdAndMovementNo(tenantId, no)));
        m.setType(type);
        m.setAmount(amount);
        m.setCurrency(currency);
        m.setBranchId(branchId);
        m.setStatus(status);
        m.setBusinessDate(LocalDate.now());
        m.setReference(reference);
        m.setNarration(narration);
        m.setCreatedBy(actorId);
        return m;
    }

    /** Posts a balanced journal: debit one account, credit another, at a branch. */
    public UUID post(UUID tenantId, String sourceEventId, String eventType, String description, String currency, UUID actorId,
                     PostingService.Line... lines) {
        return postingService.post(new PostingService.Posting(tenantId, sourceEventId, eventType, LocalDate.now(), description, currency,
                List.of(lines), actorId)).getId();
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) {
            throw new AfriException("Cash belongs to an institution; sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        }
        return ctx.tenantId();
    }

    /** Dual custody: the second person must not be the one who started the movement. */
    static void requireSecondPerson(UUID first, UUID second, String what) {
        if (first != null && first.equals(second)) {
            throw new AfriException(what + " needs a second person", ResponseEnum.FORBIDDEN);
        }
    }
}
