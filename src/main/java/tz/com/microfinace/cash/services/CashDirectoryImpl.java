package tz.com.microfinace.cash.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.cash.entities.*;
import tz.com.microfinace.cash.repositories.CashMovementRepository;
import tz.com.microfinace.cash.repositories.TillRepository;
import tz.com.microfinace.cash.repositories.TillSessionRepository;
import tz.com.microfinace.cash.repositories.VaultRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CashDirectoryImpl implements CashDirectory {
    private final TillRepository tillRepository;
    private final TillSessionRepository sessionRepository;
    private final VaultRepository vaultRepository;
    private final CashMovementRepository movementRepository;
    private final CashBook book;
    private final tz.com.microfinace.cash.repositories.VaultDayRepository dayRepository;

    @Override
    @Transactional(readOnly = true)
    public boolean tillsInUse(UUID tenantId) {
        return tillRepository.existsByTenantIdAndStatus(tenantId, TillStatus.ACTIVE) || !vaultRepository.findByTenantIdOrderByCode(tenantId).isEmpty();
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal vaultCash(UUID tenantId) {
        return vaultRepository.findByTenantIdOrderByCode(tenantId).stream().map(Vault::getBalance).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal tillCash(UUID tenantId) {
        return sessionRepository.findByTenantIdAndStatusInOrderByBusinessDate(tenantId, EnumSet.of(SessionStatus.OPEN, SessionStatus.COUNTED)).stream()
                .map(TillSession::expectedBalance).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Override
    public String vaultAccount(UUID tenantId) {
        return book.settings(tenantId).getVaultAccountCode();
    }

    @Override
    public String tillAccount(UUID tenantId) {
        return book.settings(tenantId).getTillAccountCode();
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> openItems(UUID tenantId, LocalDate upTo) {
        List<String> items = new ArrayList<>();
        sessionRepository.findByTenantIdAndStatusInOrderByBusinessDate(tenantId, EnumSet.of(SessionStatus.OPEN, SessionStatus.COUNTED)).stream()
                .filter(s -> !s.getBusinessDate().isAfter(upTo))
                .forEach(s -> items.add("till " + tillRepository.findById(s.getTillId()).map(Till::getCode).orElse("?") + " of " + s.getBusinessDate()
                        + " is " + (s.getStatus() == SessionStatus.OPEN ? "still open" : "counted but not closed")));
        movementRepository.findByTenantIdAndStatusInOrderByCreatedAt(tenantId, EnumSet.of(MovementStatus.PENDING, MovementStatus.IN_TRANSIT)).stream()
                .filter(m -> !m.getBusinessDate().isAfter(upTo))
                .forEach(m -> items.add("cash movement " + m.getMovementNo() + " (" + m.getType() + ") is " + m.getStatus()));
        if (Boolean.TRUE.equals(book.settings(tenantId).getVaultCustody())) { // dual custody: the vault is closed by two custodians (BP-33 step 6)
            dayRepository.findByTenantIdAndStatusIn(tenantId, EnumSet.of(VaultDay.Status.OPENING, VaultDay.Status.OPEN, VaultDay.Status.CLOSING)).stream()
                    .filter(d -> !d.getBusinessDate().isAfter(upTo))
                    .forEach(d -> items.add("vault " + vaultRepository.findById(d.getVaultId()).map(Vault::getCode).orElse("?") + " of " + d.getBusinessDate()
                            + " is " + d.getStatus().name().toLowerCase(java.util.Locale.ROOT) + ", not closed"));
        }
        return items;
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.Map<String, BigDecimal> vaultCashByAccount(UUID tenantId) {
        String account = book.settings(tenantId).getVaultAccountCode();
        java.util.Map<String, BigDecimal> out = new java.util.TreeMap<>();
        for (Vault v : vaultRepository.findByTenantIdOrderByCode(tenantId)) out.merge(account + "|" + v.getCurrency(), v.getBalance(), BigDecimal::add);
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.Map<String, BigDecimal> tillCashByAccount(UUID tenantId) {
        String account = book.settings(tenantId).getTillAccountCode();
        java.util.Map<String, BigDecimal> out = new java.util.TreeMap<>();
        for (Vault v : vaultRepository.findByTenantIdOrderByCode(tenantId)) out.putIfAbsent(account + "|" + v.getCurrency(), BigDecimal.ZERO);
        sessionRepository.findByTenantIdAndStatusInOrderByBusinessDate(tenantId, EnumSet.of(SessionStatus.OPEN, SessionStatus.COUNTED))
                .forEach(s -> out.merge(account + "|" + s.getCurrency(), s.expectedBalance(), BigDecimal::add));
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.Optional<String> vaultOpeningProblem(UUID tenantId, UUID branchId, String currency) {
        return vaultRepository.findByTenantIdAndBranchIdAndCurrency(tenantId, branchId, currency).filter(tz.com.microfinace.cash.entities.Vault::isActive).isPresent()
                ? java.util.Optional.empty()
                : java.util.Optional.of("the branch has no active " + currency + " vault; set it up in cash management before migrating its vault cash");
    }

    @Override
    @Transactional
    public void recordVaultOpening(UUID tenantId, UUID branchId, String currency, BigDecimal amount, String reference, UUID actorId) {
        Vault vault = vaultRepository.findByTenantIdAndBranchIdAndCurrency(tenantId, branchId, currency)
                .orElseThrow(() -> new IllegalStateException("no " + currency + " vault at branch " + branchId));
        vault.setBalance(vault.getBalance().add(amount));
        vaultRepository.save(vault);
        tz.com.microfinace.cash.entities.CashMovement m = book.newMovement(tenantId, tz.com.microfinace.cash.entities.MovementType.OPENING_BALANCE, amount.abs(),
                currency, branchId, tz.com.microfinace.cash.entities.MovementStatus.POSTED, reference, "Vault cash at migration cut-over", actorId);
        m.setVaultId(vault.getId());
        m.setConfirmedBy(actorId);
        m.setConfirmedAt(java.time.LocalDateTime.now());
        movementRepository.save(m);
    }
}
