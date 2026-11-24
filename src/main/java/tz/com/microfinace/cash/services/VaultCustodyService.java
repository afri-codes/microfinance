package tz.com.microfinace.cash.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cash.entities.*;
import tz.com.microfinace.cash.repositories.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import static tz.com.microfinace.cash.services.CashBook.requireSecondPerson;

/**
 * Dual custody of the vault (BP-33 steps 1 and 6). Opening: custodian one counts by denomination, custodian two counts
 * too and the counts must agree; a difference from the books is posted as a shortage (Dr shortages, Cr vault) or an
 * overage (Dr vault, Cr overages) with a reason. Closing: every till of the vault closed, no movement waiting, the same
 * two counts, and the vault under its insurance limit unless the second custodian records why it is not.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VaultCustodyService {
    private static final EnumSet<SessionStatus> LIVE = EnumSet.of(SessionStatus.OPEN, SessionStatus.COUNTED);
    private static final EnumSet<VaultDay.Status> UNFINISHED = EnumSet.of(VaultDay.Status.OPENING, VaultDay.Status.OPEN, VaultDay.Status.CLOSING);

    private final VaultDayRepository dayRepository;
    private final VaultRepository vaultRepository;
    private final TillRepository tillRepository;
    private final TillSessionRepository sessionRepository;
    private final CashMovementRepository movementRepository;
    private final CashCountRepository countRepository;
    private final CashBook book;
    private final CashDenominations denominations;

    public record VaultCount(List<CountLine> lines, String comment, String insuranceException) {
    }

    @Transactional
    public VaultDay open(UUID vaultId, VaultCount r, AuthContext ctx) {
        Vault vault = vault(vaultId, ctx);
        dayRepository.findFirstByVaultIdAndStatusInOrderByBusinessDateDesc(vault.getId(), UNFINISHED).ifPresent(d -> {
            throw new AfriException("The vault day of " + d.getBusinessDate() + " is " + d.getStatus() + "; finish it first", ResponseEnum.VALIDATION_ERROR);
        });
        LocalDate today = LocalDate.now();
        if (dayRepository.existsByVaultIdAndBusinessDate(vault.getId(), today)) {
            throw new AfriException("The vault was already opened and closed today", ResponseEnum.VALIDATION_ERROR);
        }
        CashCount c = count(vault, r, ctx);
        VaultDay d = new VaultDay();
        d.setTenantId(vault.getTenantId());
        d.setVaultId(vault.getId());
        d.setBranchId(vault.getBranchId());
        d.setCurrency(vault.getCurrency());
        d.setBusinessDate(today);
        d.setStatus(VaultDay.Status.OPENING);
        d.setOpenCountId(c.getId());
        d.setOpenCounted(c.getCounted());
        d.setCreatedBy(ctx.userId());
        log.info("Vault {} opening counted {} by {}", vault.getCode(), c.getCounted(), ctx.userId());
        return dayRepository.save(d);
    }

    @Transactional
    public VaultDay confirmOpen(UUID dayId, VaultCount r, AuthContext ctx) {
        VaultDay d = day(dayId, VaultDay.Status.OPENING, ctx);
        requireSecondPerson(d.getCreatedBy(), ctx.userId(), "Opening the vault");
        Vault vault = vaultRepository.findById(d.getVaultId()).orElseThrow();
        CashCount c = agree(vault, d.getOpenCounted(), r, ctx);
        d.setOpenVariance(settle(vault, c.getCounted(), r.comment(), "VAULT_OPEN:" + d.getId(), "opening", ctx));
        d.setOpenConfirmedBy(ctx.userId());
        d.setOpenedAt(LocalDateTime.now());
        d.setStatus(VaultDay.Status.OPEN);
        log.info("Vault {} open for {} under dual custody ({} and {})", vault.getCode(), d.getBusinessDate(), d.getCreatedBy(), ctx.userId());
        return dayRepository.save(d);
    }

    @Transactional
    public VaultDay close(UUID dayId, VaultCount r, AuthContext ctx) {
        VaultDay d = day(dayId, VaultDay.Status.OPEN, ctx);
        Vault vault = vaultRepository.findById(d.getVaultId()).orElseThrow();
        List<String> open = tillRepository.findByTenantIdOrderByCode(d.getTenantId()).stream()
                .filter(t -> vault.getId().equals(t.getVaultId()) && !sessionRepository.findByTillIdAndStatusIn(t.getId(), LIVE).isEmpty())
                .map(Till::getCode).toList();
        if (!open.isEmpty()) throw new AfriException("Close the tills first: " + String.join(", ", open), ResponseEnum.VALIDATION_ERROR);
        if (!movementRepository.findByVaultIdAndStatusIn(vault.getId(), EnumSet.of(MovementStatus.PENDING)).isEmpty()) {
            throw new AfriException("A vault movement is waiting for confirmation; confirm or reject it first", ResponseEnum.VALIDATION_ERROR);
        }
        CashCount c = count(vault, r, ctx);
        d.setClosedBy(ctx.userId());
        d.setCloseCountId(c.getId());
        d.setCloseCounted(c.getCounted());
        d.setStatus(VaultDay.Status.CLOSING);
        return dayRepository.save(d);
    }

    @Transactional
    public VaultDay confirmClose(UUID dayId, VaultCount r, AuthContext ctx) {
        VaultDay d = day(dayId, VaultDay.Status.CLOSING, ctx);
        requireSecondPerson(d.getClosedBy(), ctx.userId(), "Closing the vault");
        Vault vault = vaultRepository.findById(d.getVaultId()).orElseThrow();
        CashCount c = agree(vault, d.getCloseCounted(), r, ctx);
        BigDecimal limit = vault.getInsuranceLimit();
        if (limit != null && c.getCounted().compareTo(limit) > 0) {
            if (r.insuranceException() == null || r.insuranceException().isBlank()) {
                throw new AfriException("The vault holds " + c.getCounted().toPlainString() + ", above its insurance limit of " + limit.toPlainString()
                        + ": bank the excess, or record why it stays overnight", ResponseEnum.VALIDATION_ERROR);
            }
            d.setInsuranceException(r.insuranceException().trim());
            log.warn("VAULT_OVER_INSURANCE {} holds {} over the limit {} overnight: {}", vault.getCode(), c.getCounted(), limit, d.getInsuranceException());
        }
        d.setCloseVariance(settle(vault, c.getCounted(), r.comment(), "VAULT_CLOSE:" + d.getId(), "closing", ctx));
        d.setCloseConfirmedBy(ctx.userId());
        d.setClosedAt(LocalDateTime.now());
        d.setStatus(VaultDay.Status.CLOSED);
        log.info("Vault {} closed for {} with {}", vault.getCode(), d.getBusinessDate(), c.getCounted());
        return dayRepository.save(d);
    }

    @Transactional(readOnly = true)
    public List<VaultDay> days(UUID vaultId, AuthContext ctx) {
        return dayRepository.findByVaultIdOrderByBusinessDateDesc(vault(vaultId, ctx).getId());
    }

    /** With custody on, vault cash moves only while the vault's day is open. */
    void requireOpen(UUID tenantId, UUID vaultId) {
        if (!Boolean.TRUE.equals(book.settings(tenantId).getVaultCustody())) return;
        VaultDay d = dayRepository.findFirstByVaultIdAndStatusInOrderByBusinessDateDesc(vaultId, UNFINISHED).orElse(null);
        if (d == null || d.getStatus() != VaultDay.Status.OPEN) {
            Vault v = vaultRepository.findById(vaultId).orElseThrow();
            throw new AfriException("Vault " + v.getCode() + " is not open: two custodians open it first", ResponseEnum.VALIDATION_ERROR);
        }
    }

    /** The second custodian's count must match the first. */
    private CashCount agree(Vault vault, BigDecimal first, VaultCount r, AuthContext ctx) {
        CashCount c = count(vault, r, ctx);
        if (c.getCounted().compareTo(first) != 0) {
            throw new AfriException("The two counts differ (" + first.toPlainString() + " and " + c.getCounted().toPlainString() + "); count again together",
                    ResponseEnum.VALIDATION_ERROR);
        }
        return c;
    }

    /** Brings the books to the counted cash: a shortage is charged to the shortages account, an overage held in suspense. */
    private BigDecimal settle(Vault vault, BigDecimal counted, String comment, String event, String when, AuthContext ctx) {
        BigDecimal variance = counted.subtract(vault.getBalance());
        if (variance.signum() == 0) return variance;
        if (comment == null || comment.isBlank()) {
            throw new AfriException("The vault counts " + counted.toPlainString() + " against " + vault.getBalance().toPlainString()
                    + " on the books; explain the " + (variance.signum() < 0 ? "shortage" : "overage"), ResponseEnum.VALIDATION_ERROR);
        }
        CashSettings s = book.settings(vault.getTenantId());
        BigDecimal amount = variance.abs();
        boolean shortage = variance.signum() < 0;
        CashMovement m = book.newMovement(vault.getTenantId(), shortage ? MovementType.SHORTAGE : MovementType.OVERAGE, amount, vault.getCurrency(),
                vault.getBranchId(), MovementStatus.POSTED, event, "Vault " + when + " count: " + comment.trim(), ctx.userId());
        m.setVaultId(vault.getId());
        m.setJournalEntryId(book.post(vault.getTenantId(), event, shortage ? "VAULT_SHORTAGE" : "VAULT_OVERAGE",
                "Vault " + vault.getCode() + " " + when + " " + (shortage ? "shortage" : "overage") + ": " + comment.trim(), vault.getCurrency(), ctx.userId(),
                shortage ? PostingService.Line.debit(s.getShortageAccountCode(), vault.getBranchId(), amount)
                        : PostingService.Line.debit(s.getVaultAccountCode(), vault.getBranchId(), amount),
                shortage ? PostingService.Line.credit(s.getVaultAccountCode(), vault.getBranchId(), amount)
                        : PostingService.Line.credit(s.getOverageAccountCode(), vault.getBranchId(), amount)));
        movementRepository.save(m);
        vault.setBalance(counted);
        vaultRepository.save(vault);
        log.warn("VAULT_VARIANCE {} {} {} at {}: {}", vault.getCode(), shortage ? "short" : "over", amount, when, comment.trim());
        return variance;
    }

    private CashCount count(Vault vault, VaultCount r, AuthContext ctx) {
        if (r == null || r.lines() == null || r.lines().isEmpty()) throw new AfriException("Count the cash by denomination", ResponseEnum.VALIDATION_ERROR);
        for (CountLine l : r.lines()) {
            if (l.getDenomination() == null || l.getDenomination().signum() <= 0 || l.getPieces() == null || l.getPieces() < 0) {
                throw new AfriException("Each line is a denomination and a number of pieces", ResponseEnum.VALIDATION_ERROR);
            }
        }
        denominations.check(vault.getTenantId(), vault.getCurrency(), r.lines());
        CashCount c = new CashCount();
        c.setTenantId(vault.getTenantId());
        c.setVaultId(vault.getId());
        c.setExpected(vault.getBalance());
        c.setCounted(r.lines().stream().map(CountLine::total).reduce(BigDecimal.ZERO, BigDecimal::add));
        c.setVariance(c.getCounted().subtract(vault.getBalance()));
        c.setComment(r.comment() == null || r.comment().isBlank() ? null : r.comment().trim());
        c.getLines().addAll(r.lines().stream().map(l -> new CountLine(l.getDenomination(), l.getPieces())).toList());
        c.setCreatedBy(ctx.userId());
        return countRepository.save(c);
    }

    private Vault vault(UUID vaultId, AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return vaultRepository.findByIdAndTenantId(vaultId, ctx.tenantId()).orElseThrow(() -> new AfriException("Vault not found", ResponseEnum.NOT_FOUND));
    }

    private VaultDay day(UUID id, VaultDay.Status status, AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        VaultDay d = dayRepository.findByIdAndTenantId(id, ctx.tenantId()).orElseThrow(() -> new AfriException("Vault day not found", ResponseEnum.NOT_FOUND));
        if (d.getStatus() != status) throw new AfriException("The vault day is " + d.getStatus() + ", not " + status, ResponseEnum.VALIDATION_ERROR);
        return d;
    }
}
