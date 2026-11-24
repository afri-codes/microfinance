package tz.com.microfinace.cash.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.entities.AccountType;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.UserService;
import tz.com.microfinace.cash.dto.*;
import tz.com.microfinace.cash.entities.*;
import tz.com.microfinace.cash.repositories.*;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static tz.com.microfinace.cash.services.CashBook.requireSecondPerson;
import static tz.com.microfinace.cash.services.CashBook.requireTenant;

@Service
@Slf4j
@RequiredArgsConstructor
public class CashServiceImpl implements CashService {
    private static final Set<SessionStatus> LIVE = EnumSet.of(SessionStatus.OPEN, SessionStatus.COUNTED);

    private final CashSettingsRepository settingsRepository;
    private final VaultRepository vaultRepository;
    private final TillRepository tillRepository;
    private final TillSessionRepository sessionRepository;
    private final CashMovementRepository movementRepository;
    private final CashCountRepository countRepository;
    private final CashBook book;
    private final TellerCashImpl tellerCash;
    private final GlAccountDirectory glAccountDirectory;
    private final OrgUnitDirectory orgUnitDirectory;
    private final UserService userService;
    private final TenantService tenantService;
    private final VaultCustodyService custody;
    private final CashDenominations denominations;

    // ---------------------------------------------------------------- settings

    @Override
    @Transactional(readOnly = true)
    public CashSettingsDto getSettings(AuthContext ctx) {
        return dto(book.settings(requireTenant(ctx)));
    }

    @Override
    @Transactional
    public CashSettingsDto updateSettings(CashSettingsDto r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        List<String> problems = new ArrayList<>();
        check(tenantId, "vault", r.getVaultAccountCode(), AccountType.ASSET, problems);
        check(tenantId, "till", r.getTillAccountCode(), AccountType.ASSET, problems);
        check(tenantId, "bank", r.getBankAccountCode(), AccountType.ASSET, problems);
        check(tenantId, "cash in transit", r.getTransitAccountCode(), AccountType.ASSET, problems);
        check(tenantId, "teller shortages", r.getShortageAccountCode(), AccountType.ASSET, problems);
        check(tenantId, "cash overages", r.getOverageAccountCode(), null, problems);
        if (!problems.isEmpty()) {
            throw new AfriException(String.join("; ", problems), ResponseEnum.VALIDATION_ERROR);
        }
        CashSettings s = settingsRepository.findByTenantId(tenantId).orElseGet(() -> {
            CashSettings fresh = new CashSettings();
            fresh.setTenantId(tenantId);
            fresh.setCreatedBy(ctx.userId());
            return fresh;
        });
        s.setVaultAccountCode(r.getVaultAccountCode().trim());
        s.setTillAccountCode(r.getTillAccountCode().trim());
        s.setBankAccountCode(r.getBankAccountCode().trim());
        s.setTransitAccountCode(r.getTransitAccountCode().trim());
        s.setShortageAccountCode(r.getShortageAccountCode().trim());
        s.setOverageAccountCode(r.getOverageAccountCode().trim());
        if (r.getVaultCustody() != null) s.setVaultCustody(r.getVaultCustody());
        s.setUpdatedBy(ctx.userId());
        return dto(settingsRepository.save(s));
    }

    // ---------------------------------------------------------------- vaults

    @Override
    @Transactional(readOnly = true)
    public List<VaultResponse> getVaults(AuthContext ctx) {
        return vaultRepository.findByTenantIdOrderByCode(requireTenant(ctx)).stream().map(VaultResponse::from).toList();
    }

    @Override
    @Transactional
    public VaultResponse createVault(VaultRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        orgUnitDirectory.requireOperatingUnit(tenantId, r.getBranchId());
        String currency = r.getCurrency() != null ? r.getCurrency() : baseCurrency(tenantId);
        String code = r.getCode().trim().toUpperCase(Locale.ROOT);
        if (vaultRepository.existsByTenantIdAndCodeIgnoreCase(tenantId, code)) {
            throw new AfriException("Vault code " + code + " is already used", ResponseEnum.VALIDATION_ERROR);
        }
        if (vaultRepository.findByTenantIdAndBranchIdAndCurrency(tenantId, r.getBranchId(), currency).isPresent()) {
            throw new AfriException("The branch already has a " + currency + " vault", ResponseEnum.VALIDATION_ERROR);
        }
        Vault v = new Vault();
        v.setTenantId(tenantId);
        v.setBranchId(r.getBranchId());
        v.setCode(code);
        v.setName(r.getName().trim());
        v.setCurrency(currency);
        v.setInsuranceLimit(r.getInsuranceLimit());
        v.setCreatedBy(ctx.userId());
        return VaultResponse.from(vaultRepository.save(v));
    }

    @Override
    @Transactional
    public MovementResponse requestBankMovement(UUID vaultId, boolean toBank, AmountRequest r, AuthContext ctx) {
        Vault vault = findVault(vaultId, ctx);
        if (toBank && vault.getBalance().compareTo(r.getAmount()) < 0) {
            throw new AfriException("The vault holds " + vault.getBalance().toPlainString(), ResponseEnum.VALIDATION_ERROR);
        }
        CashMovement m = book.newMovement(vault.getTenantId(), toBank ? MovementType.BANK_DEPOSIT : MovementType.BANK_WITHDRAWAL, r.getAmount(),
                vault.getCurrency(), vault.getBranchId(), MovementStatus.PENDING, blankToNull(r.getReference()), blankToNull(r.getNarration()), ctx.userId());
        m.setVaultId(vault.getId());
        return MovementResponse.from(movementRepository.save(m));
    }

    @Override
    @Transactional
    public MovementResponse requestTransfer(UUID vaultId, TransferRequest r, AuthContext ctx) {
        Vault from = findVault(vaultId, ctx);
        Vault to = findVault(r.getToVaultId(), ctx);
        if (from.getId().equals(to.getId()) || !from.getCurrency().equals(to.getCurrency())) {
            throw new AfriException("Send to another branch's vault in the same currency", ResponseEnum.VALIDATION_ERROR);
        }
        if (from.getBalance().compareTo(r.getAmount()) < 0) {
            throw new AfriException("The vault holds " + from.getBalance().toPlainString(), ResponseEnum.VALIDATION_ERROR);
        }
        CashMovement m = book.newMovement(from.getTenantId(), MovementType.TRANSFER, r.getAmount(), from.getCurrency(), from.getBranchId(),
                MovementStatus.PENDING, null, blankToNull(r.getNarration()), ctx.userId());
        m.setVaultId(from.getId());
        m.setToVaultId(to.getId());
        return MovementResponse.from(movementRepository.save(m));
    }

    @Override
    @Transactional(readOnly = true)
    public List<MovementResponse> getPendingMovements(AuthContext ctx) {
        return movementRepository.findByTenantIdAndStatusInOrderByCreatedAt(requireTenant(ctx), EnumSet.of(MovementStatus.PENDING, MovementStatus.IN_TRANSIT))
                .stream().map(MovementResponse::from).toList();
    }

    @Override
    @Transactional
    public MovementResponse confirmMovement(UUID movementId, AuthContext ctx) {
        CashMovement m = findMovement(movementId, ctx);
        if (m.getStatus() != MovementStatus.PENDING) {
            throw new AfriException(m.getMovementNo() + " is " + m.getStatus() + ", not waiting for confirmation", ResponseEnum.VALIDATION_ERROR);
        }
        requireSecondPerson(m.getCreatedBy(), ctx.userId(), "A vault movement");
        custody.requireOpen(m.getTenantId(), m.getVaultId()); // dual custody (BP-33): vault cash moves only on an open vault day
        CashSettings s = book.settings(m.getTenantId());
        UUID branch = m.getBranchId();
        Vault vault = vaultRepository.findById(m.getVaultId()).orElseThrow();
        String event = "CASH:" + m.getId();
        UUID journal;
        switch (m.getType()) {
            case FLOAT -> {
                TillSession session = liveSession(m.getTillSessionId(), SessionStatus.OPEN);
                takeFromVault(vault, m.getAmount());
                session.setCashIn(session.getCashIn().add(m.getAmount()));
                sessionRepository.save(session);
                journal = book.post(m.getTenantId(), event, "CASH_FLOAT", "Float to till " + m.getMovementNo(), m.getCurrency(), ctx.userId(),
                        PostingService.Line.debit(s.getTillAccountCode(), branch, m.getAmount()),
                        PostingService.Line.credit(s.getVaultAccountCode(), branch, m.getAmount()));
            }
            case RETURN -> {
                TillSession session = liveSession(m.getTillSessionId(), SessionStatus.OPEN);
                if (session.expectedBalance().compareTo(m.getAmount()) < 0) {
                    throw new AfriException("The till no longer holds " + m.getAmount().toPlainString(), ResponseEnum.VALIDATION_ERROR);
                }
                session.setCashOut(session.getCashOut().add(m.getAmount()));
                sessionRepository.save(session);
                vault.setBalance(vault.getBalance().add(m.getAmount()));
                journal = book.post(m.getTenantId(), event, "CASH_RETURN", "Till cash to vault " + m.getMovementNo(), m.getCurrency(), ctx.userId(),
                        PostingService.Line.debit(s.getVaultAccountCode(), branch, m.getAmount()),
                        PostingService.Line.credit(s.getTillAccountCode(), branch, m.getAmount()));
            }
            case BANK_DEPOSIT -> {
                takeFromVault(vault, m.getAmount());
                journal = book.post(m.getTenantId(), event, "CASH_BANKED", "Vault cash to bank " + m.getMovementNo(), m.getCurrency(), ctx.userId(),
                        PostingService.Line.debit(s.getBankAccountCode(), branch, m.getAmount()),
                        PostingService.Line.credit(s.getVaultAccountCode(), branch, m.getAmount()));
            }
            case BANK_WITHDRAWAL -> {
                vault.setBalance(vault.getBalance().add(m.getAmount()));
                journal = book.post(m.getTenantId(), event, "CASH_FROM_BANK", "Bank cash to vault " + m.getMovementNo(), m.getCurrency(), ctx.userId(),
                        PostingService.Line.debit(s.getVaultAccountCode(), branch, m.getAmount()),
                        PostingService.Line.credit(s.getBankAccountCode(), branch, m.getAmount()));
            }
            case TRANSFER -> {
                takeFromVault(vault, m.getAmount());
                journal = book.post(m.getTenantId(), event, "CASH_TRANSFER_SENT", "Cash sent to another branch " + m.getMovementNo(), m.getCurrency(),
                        ctx.userId(), PostingService.Line.debit(s.getTransitAccountCode(), branch, m.getAmount()),
                        PostingService.Line.credit(s.getVaultAccountCode(), branch, m.getAmount()));
            }
            default -> throw new AfriException(m.getType() + " movements are not confirmed", ResponseEnum.VALIDATION_ERROR);
        }
        vaultRepository.save(vault);
        m.setStatus(m.getType() == MovementType.TRANSFER ? MovementStatus.IN_TRANSIT : MovementStatus.POSTED);
        m.setConfirmedBy(ctx.userId());
        m.setConfirmedAt(LocalDateTime.now());
        m.setJournalEntryId(journal);
        log.info("Cash movement {} ({} {}) confirmed by {}", m.getMovementNo(), m.getType(), m.getAmount(), ctx.userId());
        return MovementResponse.from(movementRepository.save(m));
    }

    @Override
    @Transactional
    public MovementResponse receiveTransfer(UUID movementId, AuthContext ctx) {
        CashMovement m = findMovement(movementId, ctx);
        if (m.getType() != MovementType.TRANSFER || m.getStatus() != MovementStatus.IN_TRANSIT) {
            throw new AfriException(m.getMovementNo() + " is not a transfer on its way", ResponseEnum.VALIDATION_ERROR);
        }
        requireSecondPerson(m.getCreatedBy(), ctx.userId(), "Receiving a transfer");
        requireSecondPerson(m.getConfirmedBy(), ctx.userId(), "Receiving a transfer");
        Vault to = vaultRepository.findById(m.getToVaultId()).orElseThrow();
        custody.requireOpen(m.getTenantId(), to.getId());
        CashSettings s = book.settings(m.getTenantId());
        to.setBalance(to.getBalance().add(m.getAmount()));
        vaultRepository.save(to);
        m.setReceiptJournalEntryId(book.post(m.getTenantId(), "CASH:" + m.getId() + ":RECEIVED", "CASH_TRANSFER_RECEIVED",
                "Cash received from another branch " + m.getMovementNo(), m.getCurrency(), ctx.userId(),
                PostingService.Line.debit(s.getVaultAccountCode(), to.getBranchId(), m.getAmount()),
                PostingService.Line.credit(s.getTransitAccountCode(), to.getBranchId(), m.getAmount())));
        m.setStatus(MovementStatus.POSTED);
        return MovementResponse.from(movementRepository.save(m));
    }

    @Override
    @Transactional
    public MovementResponse rejectMovement(UUID movementId, String comment, AuthContext ctx) {
        CashMovement m = findMovement(movementId, ctx);
        if (m.getStatus() != MovementStatus.PENDING) {
            throw new AfriException(m.getMovementNo() + " is " + m.getStatus() + ", not waiting for confirmation", ResponseEnum.VALIDATION_ERROR);
        }
        if (comment == null || comment.isBlank()) {
            throw new AfriException("Say why the movement is rejected", ResponseEnum.VALIDATION_ERROR);
        }
        m.setStatus(MovementStatus.REJECTED);
        m.setConfirmedBy(ctx.userId());
        m.setConfirmedAt(LocalDateTime.now());
        m.setNarration(blankToNull((m.getNarration() == null ? "" : m.getNarration() + " | ") + "Rejected: " + comment.trim()));
        return MovementResponse.from(movementRepository.save(m));
    }

    @Override
    @Transactional
    public CountResponse countVault(UUID vaultId, CountRequest r, AuthContext ctx) {
        Vault vault = findVault(vaultId, ctx);
        return CountResponse.from(saveCount(vault.getTenantId(), null, vault.getId(), true, vault.getBalance(), r, ctx));
    }

    // ---------------------------------------------------------------- tills

    @Override
    @Transactional(readOnly = true)
    public List<TillResponse> getTills(AuthContext ctx) {
        return tillRepository.findByTenantIdOrderByCode(requireTenant(ctx)).stream().map(t -> TillResponse.from(t, currentSession(t))).toList();
    }

    @Override
    @Transactional
    public TillResponse createTill(TillRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        Vault vault = findVault(r.getVaultId(), ctx);
        String code = r.getCode().trim().toUpperCase(Locale.ROOT);
        if (tillRepository.existsByTenantIdAndCodeIgnoreCase(tenantId, code)) {
            throw new AfriException("Till code " + code + " is already used", ResponseEnum.VALIDATION_ERROR);
        }
        checkTeller(r.getTellerUserId(), null, vault.getCurrency(), ctx);
        Till t = new Till();
        t.setTenantId(tenantId);
        t.setBranchId(vault.getBranchId());
        t.setVaultId(vault.getId());
        t.setCode(code);
        t.setName(r.getName().trim());
        t.setCurrency(vault.getCurrency());
        t.setTellerUserId(r.getTellerUserId());
        t.setTillLimit(r.getTillLimit());
        t.setTransactionLimit(r.getTransactionLimit());
        t.setStatus(TillStatus.ACTIVE);
        t.setCreatedBy(ctx.userId());
        return TillResponse.from(tillRepository.save(t), null);
    }

    @Override
    @Transactional
    public TillResponse updateTill(UUID tillId, TillUpdateRequest r, AuthContext ctx) {
        Till t = findTill(tillId, ctx);
        requireNoLiveSession(t);
        checkTeller(r.getTellerUserId(), t.getId(), t.getCurrency(), ctx);
        t.setName(r.getName().trim());
        t.setTellerUserId(r.getTellerUserId());
        t.setTillLimit(r.getTillLimit());
        t.setTransactionLimit(r.getTransactionLimit());
        t.setUpdatedBy(ctx.userId());
        return TillResponse.from(tillRepository.save(t), null);
    }

    @Override
    @Transactional
    public TillResponse deactivateTill(UUID tillId, AuthContext ctx) {
        Till t = findTill(tillId, ctx);
        requireNoLiveSession(t);
        t.setStatus(TillStatus.INACTIVE);
        t.setUpdatedBy(ctx.userId());
        return TillResponse.from(tillRepository.save(t), null);
    }

    // ---------------------------------------------------------------- sessions

    @Override
    @Transactional
    public SessionResponse openSession(UUID tillId, AuthContext ctx) {
        Till t = findTill(tillId, ctx);
        if (t.getStatus() != TillStatus.ACTIVE) {
            throw new AfriException("The till is inactive", ResponseEnum.VALIDATION_ERROR);
        }
        if (!t.getTellerUserId().equals(ctx.userId())) {
            throw new AfriException("Only the till's teller opens it", ResponseEnum.FORBIDDEN);
        }
        requireNoLiveSession(t);
        if (sessionRepository.findByTenantIdAndTellerUserIdAndStatus(t.getTenantId(), ctx.userId(), SessionStatus.OPEN).stream()
                .anyMatch(o -> o.getCurrency().equals(t.getCurrency()))) {
            throw new AfriException("You already have an open " + t.getCurrency() + " till", ResponseEnum.VALIDATION_ERROR);
        }
        TillSession s = new TillSession();
        s.setTenantId(t.getTenantId());
        s.setTillId(t.getId());
        s.setBranchId(t.getBranchId());
        s.setTellerUserId(ctx.userId());
        s.setBusinessDate(LocalDate.now());
        s.setCurrency(t.getCurrency());
        s.setStatus(SessionStatus.OPEN);
        s.setCreatedBy(ctx.userId());
        log.info("Till {} opened by {}", t.getCode(), ctx.userId());
        return session(sessionRepository.save(s), false);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SessionResponse> getSessions(SessionStatus status, AuthContext ctx) {
        Set<SessionStatus> statuses = status == null ? EnumSet.allOf(SessionStatus.class) : EnumSet.of(status);
        return sessionRepository.findByTenantIdAndStatusInOrderByBusinessDate(requireTenant(ctx), statuses).stream().map(s -> session(s, false)).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public SessionResponse getSession(UUID sessionId, AuthContext ctx) {
        return session(findSession(sessionId, ctx), true);
    }

    @Override
    @Transactional
    public MovementResponse requestFloat(UUID sessionId, AmountRequest r, AuthContext ctx) {
        TillSession s = tellersOpenSession(sessionId, ctx);
        Till t = tillRepository.findById(s.getTillId()).orElseThrow();
        CashMovement m = book.newMovement(s.getTenantId(), MovementType.FLOAT, r.getAmount(), s.getCurrency(), s.getBranchId(), MovementStatus.PENDING,
                blankToNull(r.getReference()), blankToNull(r.getNarration()), ctx.userId());
        m.setVaultId(t.getVaultId());
        m.setTillSessionId(s.getId());
        return MovementResponse.from(movementRepository.save(m));
    }

    @Override
    @Transactional
    public MovementResponse returnCash(UUID sessionId, AmountRequest r, AuthContext ctx) {
        TillSession s = tellersOpenSession(sessionId, ctx);
        if (tellerCash.available(s).compareTo(r.getAmount()) < 0) {
            throw new AfriException("The till holds " + tellerCash.available(s).toPlainString() + " not already being returned", ResponseEnum.VALIDATION_ERROR);
        }
        Till t = tillRepository.findById(s.getTillId()).orElseThrow();
        CashMovement m = book.newMovement(s.getTenantId(), MovementType.RETURN, r.getAmount(), s.getCurrency(), s.getBranchId(), MovementStatus.PENDING,
                blankToNull(r.getReference()), blankToNull(r.getNarration()), ctx.userId());
        m.setVaultId(t.getVaultId());
        m.setTillSessionId(s.getId());
        return MovementResponse.from(movementRepository.save(m));
    }

    @Override
    @Transactional
    public SessionResponse submitCount(UUID sessionId, CountRequest r, AuthContext ctx) {
        TillSession s = tellersOpenSession(sessionId, ctx);
        if (movementRepository.findByTillSessionIdOrderByCreatedAt(s.getId()).stream().anyMatch(m -> m.getStatus() == MovementStatus.PENDING)) {
            throw new AfriException("A float or return is waiting for confirmation; finish it first", ResponseEnum.VALIDATION_ERROR);
        }
        CashCount count = saveCount(s.getTenantId(), s.getId(), null, false, s.expectedBalance(), r, ctx);
        s.setCountedBalance(count.getCounted());
        s.setVariance(count.getVariance());
        s.setCountId(count.getId());
        s.setCountedAt(LocalDateTime.now());
        s.setStatus(SessionStatus.COUNTED);
        log.info("Till session {} counted: expected {}, counted {}", s.getId(), count.getExpected(), count.getCounted());
        return session(sessionRepository.save(s), true);
    }

    @Override
    @Transactional
    public SessionResponse approveClose(UUID sessionId, String comment, AuthContext ctx) {
        TillSession s = liveSession(findSession(sessionId, ctx).getId(), SessionStatus.COUNTED);
        requireSecondPerson(s.getTellerUserId(), ctx.userId(), "Closing a till");
        if (countRepository.existsByTillSessionIdAndInvestigation(s.getId(), "OPEN")) {
            throw new AfriException("A surprise count of this till did not agree; record the finding of the investigation first", ResponseEnum.VALIDATION_ERROR);
        }
        BigDecimal variance = s.getVariance();
        if (variance.signum() != 0 && (comment == null || comment.isBlank())) {
            throw new AfriException("Explain the " + (variance.signum() < 0 ? "shortage" : "overage") + " of " + variance.abs().toPlainString(),
                    ResponseEnum.VALIDATION_ERROR);
        }
        Till t = tillRepository.findById(s.getTillId()).orElseThrow();
        Vault vault = vaultRepository.findById(t.getVaultId()).orElseThrow();
        CashSettings cs = book.settings(s.getTenantId());
        UUID branch = s.getBranchId();
        List<PostingService.Line> lines = new ArrayList<>();
        if (variance.signum() < 0) {
            lines.add(PostingService.Line.debit(cs.getShortageAccountCode(), branch, variance.negate()));
            lines.add(PostingService.Line.credit(cs.getTillAccountCode(), branch, variance.negate()));
        } else if (variance.signum() > 0) {
            lines.add(PostingService.Line.debit(cs.getTillAccountCode(), branch, variance));
            lines.add(PostingService.Line.credit(cs.getOverageAccountCode(), branch, variance));
        }
        if (s.getCountedBalance().signum() > 0) {
            lines.add(PostingService.Line.debit(cs.getVaultAccountCode(), branch, s.getCountedBalance()));
            lines.add(PostingService.Line.credit(cs.getTillAccountCode(), branch, s.getCountedBalance()));
        }
        UUID journal = lines.isEmpty() ? null : book.post(s.getTenantId(), "CASH_CLOSE:" + s.getId(), "TILL_CLOSED", "Till " + t.getCode()
                + " closed", s.getCurrency(), ctx.userId(), lines.toArray(PostingService.Line[]::new));
        if (variance.signum() != 0) {
            record(s, variance.signum() < 0 ? MovementType.SHORTAGE : MovementType.OVERAGE, variance.abs(), comment, journal, ctx);
        }
        if (s.getCountedBalance().signum() > 0) {
            CashMovement back = record(s, MovementType.CLOSING_RETURN, s.getCountedBalance(), "Closing cash to vault", journal, ctx);
            back.setVaultId(vault.getId());
            movementRepository.save(back);
            vault.setBalance(vault.getBalance().add(s.getCountedBalance()));
            vaultRepository.save(vault);
        }
        s.setStatus(SessionStatus.CLOSED);
        s.setClosedBy(ctx.userId());
        s.setClosedAt(LocalDateTime.now());
        s.setCloseComment(blankToNull(comment));
        log.info("Till {} closed by {} (variance {})", t.getCode(), ctx.userId(), variance);
        return session(sessionRepository.save(s), true);
    }

    @Override
    @Transactional
    public SessionResponse rejectCount(UUID sessionId, String comment, AuthContext ctx) {
        TillSession s = liveSession(findSession(sessionId, ctx).getId(), SessionStatus.COUNTED);
        requireSecondPerson(s.getTellerUserId(), ctx.userId(), "Sending a count back");
        s.setStatus(SessionStatus.OPEN);
        s.setCountedBalance(null);
        s.setVariance(null);
        s.setCountId(null);
        s.setCountedAt(null);
        s.setCloseComment(blankToNull(comment));
        return session(sessionRepository.save(s), true);
    }

    @Override
    @Transactional
    public CountResponse surpriseCount(UUID sessionId, CountRequest r, AuthContext ctx) {
        TillSession s = liveSession(findSession(sessionId, ctx).getId(), SessionStatus.OPEN);
        requireSecondPerson(s.getTellerUserId(), ctx.userId(), "A surprise count");
        CashCount count = saveCount(s.getTenantId(), s.getId(), null, true, s.expectedBalance(), r, ctx);
        if (count.getVariance().signum() != 0) {
            log.warn("Surprise count of till session {} by {}: variance {}", s.getId(), ctx.userId(), count.getVariance());
        }
        return CountResponse.from(count);
    }

    /** Surprise counts that did not agree and wait for a finding (BP-33 step 8). */
    @Override
    @Transactional(readOnly = true)
    public List<CountResponse> investigations(AuthContext ctx) {
        return countRepository.findByTenantIdAndInvestigationOrderByCreatedAt(requireTenant(ctx), "OPEN").stream().map(CountResponse::from).toList();
    }

    /** Someone other than who counted records what the investigation found; the books move only through the closing count. */
    @Override
    @Transactional
    public CountResponse resolveInvestigation(UUID countId, String finding, AuthContext ctx) {
        CashCount c = countRepository.findByIdAndTenantId(countId, requireTenant(ctx)).orElseThrow(() -> new AfriException("Count not found", ResponseEnum.NOT_FOUND));
        if (!"OPEN".equals(c.getInvestigation())) throw new AfriException("The count has no open investigation", ResponseEnum.VALIDATION_ERROR);
        requireSecondPerson(c.getCreatedBy(), ctx.userId(), "Closing an investigation");
        if (finding == null || finding.isBlank()) throw new AfriException("Record what the investigation found", ResponseEnum.VALIDATION_ERROR);
        c.setInvestigation("RESOLVED");
        c.setFinding(finding.trim());
        c.setResolvedBy(ctx.userId());
        c.setResolvedAt(LocalDateTime.now());
        log.info("Surprise count {} investigated by {}: {}", c.getId(), ctx.userId(), c.getFinding());
        return CountResponse.from(countRepository.save(c));
    }

    @Override
    @Transactional(readOnly = true)
    public CashPosition position(UUID branchId, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        orgUnitDirectory.requireActiveUnit(tenantId, branchId); // another institution's branch is reported as not found
        List<Vault> vaults = vaultRepository.findByTenantIdAndBranchId(tenantId, branchId);
        List<SessionResponse> sessions = sessionRepository.findByTenantIdAndStatusInOrderByBusinessDate(tenantId, LIVE).stream()
                .filter(s -> s.getBranchId().equals(branchId)).map(s -> session(s, false)).toList();
        List<CashMovement> inTransit = movementRepository.findByTenantIdAndStatusInOrderByCreatedAt(tenantId, EnumSet.of(MovementStatus.IN_TRANSIT)).stream()
                .filter(m -> m.getBranchId().equals(branchId)).toList();
        // totals per currency: a USD vault is never added to the TZS cash (E-30)
        java.util.SortedSet<String> currencies = new java.util.TreeSet<>();
        vaults.forEach(v -> currencies.add(v.getCurrency()));
        sessions.forEach(x -> currencies.add(x.getCurrency()));
        List<CashPosition.Totals> totals = currencies.stream().map(c -> new CashPosition.Totals(c,
                vaults.stream().filter(v -> v.getCurrency().equals(c)).map(Vault::getBalance).reduce(BigDecimal.ZERO, BigDecimal::add),
                sessions.stream().filter(x -> x.getCurrency().equals(c)).map(SessionResponse::getExpectedBalance).reduce(BigDecimal.ZERO, BigDecimal::add),
                inTransit.stream().filter(m -> m.getCurrency().equals(c)).map(CashMovement::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add))).toList();
        String main;
        try {
            main = baseCurrency(tenantId);
        } catch (AfriException e) {
            main = currencies.isEmpty() ? null : currencies.first();
        }
        String base = main;
        CashPosition.Totals t = totals.stream().filter(x -> x.currency().equals(base)).findFirst()
                .orElse(new CashPosition.Totals(base, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
        return new CashPosition(branchId, base, t.vaultCash(), t.tillCash(), t.inTransitOut(), vaults.stream().map(VaultResponse::from).toList(), sessions,
                totals);
    }

    // ---------------------------------------------------------------- helpers

    private CashMovement record(TillSession s, MovementType type, BigDecimal amount, String narration, UUID journal, AuthContext ctx) {
        CashMovement m = book.newMovement(s.getTenantId(), type, amount, s.getCurrency(), s.getBranchId(), MovementStatus.POSTED, null,
                blankToNull(narration), ctx.userId());
        m.setTillSessionId(s.getId());
        m.setConfirmedBy(ctx.userId());
        m.setConfirmedAt(LocalDateTime.now());
        m.setJournalEntryId(journal);
        return movementRepository.save(m);
    }

    private CashCount saveCount(UUID tenantId, UUID sessionId, UUID vaultId, boolean surprise, BigDecimal expected, CountRequest r, AuthContext ctx) {
        String currency = sessionId != null ? sessionRepository.findById(sessionId).map(TillSession::getCurrency).orElse(null)
                : vaultRepository.findById(vaultId).map(Vault::getCurrency).orElse(null);
        if (currency != null) denominations.check(tenantId, currency, r.getLines());
        BigDecimal counted = r.getLines().stream().map(CountLine::total).reduce(BigDecimal.ZERO, BigDecimal::add);
        CashCount c = new CashCount();
        c.setTenantId(tenantId);
        c.setTillSessionId(sessionId);
        c.setVaultId(vaultId);
        c.setSurprise(surprise);
        c.setExpected(expected);
        c.setCounted(counted);
        c.setVariance(counted.subtract(expected));
        c.setComment(blankToNull(r.getComment()));
        c.getLines().addAll(r.getLines().stream().map(l -> new CountLine(l.getDenomination(), l.getPieces())).toList());
        c.setCreatedBy(ctx.userId());
        if (surprise && c.getVariance().signum() != 0) {
            c.setInvestigation("OPEN");
            log.warn("CASH_SURPRISE_VARIANCE {} {}: expected {}, counted {}, by {}", sessionId != null ? "till session" : "vault",
                    sessionId != null ? sessionId : vaultId, expected, c.getCounted(), ctx.userId());
        }
        return countRepository.save(c);
    }

    private void takeFromVault(Vault vault, BigDecimal amount) {
        if (vault.getBalance().compareTo(amount) < 0) {
            throw new AfriException("The vault holds " + vault.getBalance().toPlainString() + ", less than " + amount.toPlainString(),
                    ResponseEnum.VALIDATION_ERROR);
        }
        vault.setBalance(vault.getBalance().subtract(amount));
    }

    /** One active till per teller and currency: a teller may hold a TZS and a USD till side by side. */
    private void checkTeller(UUID tellerUserId, UUID tillId, String currency, AuthContext ctx) {
        userService.getUser(tellerUserId, ctx); // a user of this institution
        boolean hasAnother = tillRepository.findByTenantIdAndTellerUserIdAndStatus(ctx.tenantId(), tellerUserId, TillStatus.ACTIVE).stream()
                .anyMatch(t -> !t.getId().equals(tillId) && t.getCurrency().equals(currency));
        if (hasAnother) {
            throw new AfriException("The teller already has an active " + currency + " till", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private void requireNoLiveSession(Till t) {
        if (!sessionRepository.findByTillIdAndStatusIn(t.getId(), LIVE).isEmpty()) {
            throw new AfriException("Till " + t.getCode() + " has a session that is not closed", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private UUID currentSession(Till t) {
        return sessionRepository.findByTillIdAndStatusIn(t.getId(), LIVE).stream().findFirst().map(TillSession::getId).orElse(null);
    }

    private TillSession tellersOpenSession(UUID sessionId, AuthContext ctx) {
        TillSession s = liveSession(findSession(sessionId, ctx).getId(), SessionStatus.OPEN);
        if (!s.getTellerUserId().equals(ctx.userId())) {
            throw new AfriException("Only the till's teller does this", ResponseEnum.FORBIDDEN);
        }
        return s;
    }

    private TillSession liveSession(UUID sessionId, SessionStatus required) {
        TillSession s = sessionRepository.findById(sessionId).orElseThrow();
        if (s.getStatus() != required) {
            throw new AfriException("The till session is " + s.getStatus() + ", not " + required, ResponseEnum.VALIDATION_ERROR);
        }
        return s;
    }

    private SessionResponse session(TillSession s, boolean withMovements) {
        Till t = tillRepository.findById(s.getTillId()).orElseThrow();
        return new SessionResponse(s.getId(), t.getId(), t.getCode(), s.getTellerUserId(), s.getBusinessDate(), s.getCurrency(), s.getStatus(),
                s.getCashIn(), s.getCashOut(), s.expectedBalance(),
                t.getTillLimit() != null && s.expectedBalance().compareTo(t.getTillLimit()) > 0, s.getCountedBalance(), s.getVariance(),
                s.getCountedAt(), s.getClosedBy(), s.getClosedAt(), s.getCloseComment(),
                withMovements ? movementRepository.findByTillSessionIdOrderByCreatedAt(s.getId()).stream().map(MovementResponse::from).toList() : null);
    }

    private void check(UUID tenantId, String what, String code, AccountType type, List<String> problems) {
        glAccountDirectory.postingProblem(tenantId, code.trim(), type).ifPresent(p -> problems.add(what + ": " + p));
    }

    private String baseCurrency(UUID tenantId) {
        try {
            String c = tenantService.getSettings(tenantId).getBaseCurrency();
            if (c != null) return c;
        } catch (AfriException e) {
            // no settings yet
        }
        throw new AfriException("Give the vault currency", ResponseEnum.VALIDATION_ERROR);
    }

    private Vault findVault(UUID id, AuthContext ctx) {
        return vaultRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Vault not found", ResponseEnum.NOT_FOUND));
    }

    private Till findTill(UUID id, AuthContext ctx) {
        return tillRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Till not found", ResponseEnum.NOT_FOUND));
    }

    private TillSession findSession(UUID id, AuthContext ctx) {
        return sessionRepository.findByIdAndTenantId(id, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Till session not found", ResponseEnum.NOT_FOUND));
    }

    private CashMovement findMovement(UUID id, AuthContext ctx) {
        return movementRepository.findByIdAndTenantId(id, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Cash movement not found", ResponseEnum.NOT_FOUND));
    }

    private static CashSettingsDto dto(CashSettings s) {
        return new CashSettingsDto(s.getVaultAccountCode(), s.getTillAccountCode(), s.getBankAccountCode(), s.getTransitAccountCode(),
                s.getShortageAccountCode(), s.getOverageAccountCode(), Boolean.TRUE.equals(s.getVaultCustody()));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
