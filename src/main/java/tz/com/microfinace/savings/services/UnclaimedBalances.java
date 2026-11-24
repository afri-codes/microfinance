package tz.com.microfinace.savings.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.eod.services.SubledgerSource;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.GlRole;
import tz.com.microfinace.product.services.ProductCatalog;
import tz.com.microfinace.savings.entities.*;
import tz.com.microfinace.savings.repositories.SavingsAccountRepository;
import tz.com.microfinace.savings.repositories.SavingsHoldRepository;
import tz.com.microfinace.savings.repositories.UnclaimedItemRepository;
import tz.com.microfinace.savings.repositories.UnclaimedRunRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Unclaimed balances (BP-16). Finance prepares a run: every dormant account with a balance and no customer activity for
 * the statutory period; accounts with holds, liens or interest not yet credited are listed as excluded with the reason.
 * Items can be excluded by hand (the customer was traced). Compliance signs it off (not the preparer): each included
 * balance moves to unclaimed balances payable (Dr savings, Cr 2560) and the account closes as unclaimed. Finance records
 * the remittance to the authority (Dr 2560, Cr bank). A customer who comes back before the remittance gets the balance
 * restored to a reopened account; after it, they claim from the authority.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UnclaimedBalances implements SubledgerSource {
    public static final String UNCLAIMED_PAYABLE = "2560";

    private final UnclaimedRunRepository runRepository;
    private final UnclaimedItemRepository itemRepository;
    private final SavingsAccountRepository accountRepository;
    private final SavingsHoldRepository holdRepository;
    private final SavingsBook book;
    private final ProductCatalog productCatalog;
    private final PostingService postingService;
    private final GlAccountDirectory glAccounts;

    public record RunRequest(LocalDate asOf, Integer statutoryMonths, String authority) {
    }

    public record Remittance(LocalDate remittedOn, String reference) {
    }

    public record RunView(UnclaimedRun run, Map<String, BigDecimal> includedByCurrency, List<UnclaimedItem> items) {
    }

    @Transactional
    public RunView prepare(RunRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.statutoryMonths() == null || r.authority() == null || r.authority().isBlank()) {
            throw new AfriException("Give the statutory period in months and the authority the balances go to", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.statutoryMonths() < 12) throw new AfriException("A statutory period is at least 12 months", ResponseEnum.VALIDATION_ERROR);
        if (runRepository.existsByTenantIdAndStatus(tenantId, UnclaimedRun.Status.PREPARED)) throw new AfriException("Finish the prepared run first", ResponseEnum.VALIDATION_ERROR);
        LocalDate asOf = r.asOf() == null ? LocalDate.now() : r.asOf();
        if (asOf.isAfter(LocalDate.now())) throw new AfriException("A run is as of today or earlier", ResponseEnum.VALIDATION_ERROR);
        UnclaimedRun run = new UnclaimedRun();
        run.setTenantId(tenantId);
        run.setRunNo(DocumentNumbers.next("UNC", no -> runRepository.existsByTenantIdAndRunNo(tenantId, no)));
        run.setAsOf(asOf);
        run.setStatutoryMonths(r.statutoryMonths());
        run.setAuthority(r.authority().trim());
        run.setPreparedBy(ctx.userId());
        run.setCreatedBy(ctx.userId());
        run = runRepository.save(run);
        LocalDate quietSince = asOf.minusMonths(r.statutoryMonths());
        for (SavingsAccount a : accountRepository.findByTenantIdAndStatusInOrderByAccountNo(tenantId, EnumSet.of(SavingsAccountStatus.DORMANT))) {
            LocalDate last = a.getLastCustomerActivityOn() != null ? a.getLastCustomerActivityOn() : Optional.ofNullable(a.getCreatedAt()).map(LocalDateTime::toLocalDate).orElse(null);
            if (last == null || !last.isBefore(quietSince) || a.getLedgerBalance().signum() <= 0) continue;
            if (!itemRepository.findByAccountIdAndStatusIn(a.getId(), EnumSet.of(UnclaimedItem.Status.INCLUDED, UnclaimedItem.Status.TRANSFERRED)).isEmpty()) continue;
            UnclaimedItem i = new UnclaimedItem();
            i.setRunId(run.getId());
            i.setAccountId(a.getId());
            i.setAccountNo(a.getAccountNo());
            i.setCustomerId(a.getCustomerId());
            i.setBranchId(a.getBranchId());
            i.setCurrency(a.getCurrency());
            i.setAmount(a.getLedgerBalance());
            i.setLastActivityOn(last);
            String why = holdRepository.findByAccountIdAndStatus(a.getId(), HoldStatus.ACTIVE).isEmpty() ? null : "the account has an active hold, lien or freeze";
            if (why == null && (a.getAccruedInterest().signum() != 0 || a.getAccruedInLedger().signum() != 0)) why = "interest accrued but not yet credited; run after interest posting";
            if (why != null) {
                i.setStatus(UnclaimedItem.Status.EXCLUDED);
                i.setNote(why);
            }
            i.setCreatedBy(ctx.userId());
            itemRepository.save(i);
        }
        return view(run);
    }

    /** Before sign-off: an account is left out (the customer was traced) or put back in. */
    @Transactional
    public UnclaimedItem setIncluded(UUID itemId, boolean included, String note, AuthContext ctx) {
        UnclaimedItem i = itemRepository.findById(itemId).orElseThrow(() -> new AfriException("Item not found", ResponseEnum.NOT_FOUND));
        UnclaimedRun run = find(i.getRunId(), ctx);
        if (run.getStatus() != UnclaimedRun.Status.PREPARED) throw new AfriException("The run is " + run.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (i.getStatus() != UnclaimedItem.Status.INCLUDED && i.getStatus() != UnclaimedItem.Status.EXCLUDED) throw new AfriException("The item is " + i.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (!included && (note == null || note.isBlank())) throw new AfriException("Say why it is left out", ResponseEnum.VALIDATION_ERROR);
        i.setStatus(included ? UnclaimedItem.Status.INCLUDED : UnclaimedItem.Status.EXCLUDED);
        i.setNote(note == null || note.isBlank() ? null : note.trim());
        return itemRepository.save(i);
    }

    /** Compliance sign-off by someone other than the preparer: the included balances move to unclaimed balances payable. */
    @Transactional
    public RunView signOff(UUID runId, AuthContext ctx) {
        UnclaimedRun run = find(runId, ctx);
        if (run.getStatus() != UnclaimedRun.Status.PREPARED) throw new AfriException("The run is " + run.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(run.getPreparedBy(), ctx.userId());
        glAccounts.ensureDefaultAccount(run.getTenantId(), UNCLAIMED_PAYABLE, ctx.userId());
        LocalDate today = LocalDate.now();
        for (UnclaimedItem i : itemRepository.findByRunIdOrderByAccountNo(run.getId())) {
            if (i.getStatus() != UnclaimedItem.Status.INCLUDED) continue;
            SavingsAccount a = accountRepository.findByIdAndTenantId(i.getAccountId(), run.getTenantId()).orElseThrow();
            if (a.getStatus() != SavingsAccountStatus.DORMANT || a.getLedgerBalance().compareTo(i.getAmount()) != 0) { // the customer came back, or the balance moved
                i.setStatus(UnclaimedItem.Status.EXCLUDED);
                i.setNote("changed since the run was prepared");
                itemRepository.save(i);
                continue;
            }
            VersionResponse v = productCatalog.getVersion(run.getTenantId(), a.getProductVersionId());
            String ref = "UNCLAIMED:" + run.getRunNo() + ":" + a.getAccountNo();
            book.apply(a, new SavingsBook.Event("SAVINGS_UNCLAIMED", "Unclaimed balance (" + run.getRunNo() + ") from", Channel.SYSTEM, today, run.getRunNo(), ref, null, ctx.userId()),
                    List.of(new SavingsBook.Leg(TransactionType.UNCLAIMED_TRANSFER, Direction.DEBIT, i.getAmount(), "Unclaimed for " + run.getStatutoryMonths() + " months: to " + run.getAuthority())),
                    List.of(book.debit(a, book.gl(v, GlRole.SAVINGS_CONTROL), i.getAmount()), book.credit(a, UNCLAIMED_PAYABLE, i.getAmount())));
            a.setStatus(SavingsAccountStatus.CLOSED);
            a.setClosedOn(today);
            a.setClosedBy(ctx.userId());
            a.setCloseReason("Unclaimed balance transferred (" + run.getRunNo() + ")");
            accountRepository.save(a);
            i.setStatus(UnclaimedItem.Status.TRANSFERRED);
            itemRepository.save(i);
        }
        run.setStatus(UnclaimedRun.Status.TRANSFERRED);
        run.setSignedOffBy(ctx.userId());
        run.setSignedOffAt(LocalDateTime.now());
        log.info("UNCLAIMED {} signed off by {}", run.getRunNo(), ctx.userId());
        runRepository.save(run);
        return view(run);
    }

    /** Paid over to the authority: Dr unclaimed balances payable, Cr bank, per currency and branch. */
    @Transactional
    public RunView remit(UUID runId, Remittance r, AuthContext ctx) {
        UnclaimedRun run = find(runId, ctx);
        if (run.getStatus() != UnclaimedRun.Status.TRANSFERRED) throw new AfriException("The run is " + run.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (r == null || r.remittedOn() == null || r.reference() == null || r.reference().isBlank()) throw new AfriException("Give the payment date and reference", ResponseEnum.VALIDATION_ERROR);
        if (r.remittedOn().isAfter(LocalDate.now())) throw new AfriException("A remittance is recorded once paid", ResponseEnum.VALIDATION_ERROR);
        Map<String, Map<UUID, BigDecimal>> owed = new TreeMap<>();
        List<UnclaimedItem> items = itemRepository.findByRunIdOrderByAccountNo(run.getId()).stream().filter(i -> i.getStatus() == UnclaimedItem.Status.TRANSFERRED).toList();
        for (UnclaimedItem i : items) owed.computeIfAbsent(i.getCurrency(), k -> new LinkedHashMap<>()).merge(i.getBranchId(), i.getAmount(), BigDecimal::add);
        String bank = book.channelAccount(run.getTenantId(), Channel.BANK);
        for (Map.Entry<String, Map<UUID, BigDecimal>> e : owed.entrySet()) {
            List<PostingService.Line> lines = new ArrayList<>();
            for (Map.Entry<UUID, BigDecimal> b : e.getValue().entrySet()) {
                lines.add(new PostingService.Line(UNCLAIMED_PAYABLE, b.getKey(), b.getValue(), null, null, null, run.getRunNo()));
                lines.add(new PostingService.Line(bank, b.getKey(), null, b.getValue(), null, null, run.getRunNo()));
            }
            postingService.post(new PostingService.Posting(run.getTenantId(), "UNCLAIMED_REMITTED:" + run.getId() + ":" + e.getKey(), "UNCLAIMED_REMITTED", r.remittedOn(),
                    "Unclaimed balances " + run.getRunNo() + " paid to " + run.getAuthority() + " (" + r.reference().trim() + ")", e.getKey(), lines, ctx.userId()));
        }
        for (UnclaimedItem i : items) {
            i.setStatus(UnclaimedItem.Status.REMITTED);
            itemRepository.save(i);
        }
        run.setStatus(UnclaimedRun.Status.REMITTED);
        run.setRemittedBy(ctx.userId());
        run.setRemittedOn(r.remittedOn());
        run.setRemittanceReference(r.reference().trim());
        runRepository.save(run);
        return view(run);
    }

    /** The customer came back before the remittance: the balance goes back to the account, which reopens as active. */
    @Transactional
    public UnclaimedItem restore(UUID itemId, String reason, AuthContext ctx) {
        UnclaimedItem i = itemRepository.findById(itemId).orElseThrow(() -> new AfriException("Item not found", ResponseEnum.NOT_FOUND));
        UnclaimedRun run = find(i.getRunId(), ctx);
        if (i.getStatus() != UnclaimedItem.Status.TRANSFERRED) {
            throw new AfriException(i.getStatus() == UnclaimedItem.Status.REMITTED ? "Already paid to " + run.getAuthority() + "; the customer claims it there" : "The item is " + i.getStatus(),
                    ResponseEnum.VALIDATION_ERROR);
        }
        if (reason == null || reason.isBlank()) throw new AfriException("Give how the customer was identified", ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(run.getSignedOffBy(), ctx.userId());
        SavingsAccount a = accountRepository.findByIdAndTenantId(i.getAccountId(), run.getTenantId()).orElseThrow();
        VersionResponse v = productCatalog.getVersion(run.getTenantId(), a.getProductVersionId());
        a.setStatus(SavingsAccountStatus.ACTIVE);
        a.setClosedOn(null);
        a.setClosedBy(null);
        a.setCloseReason(null);
        a.setLastCustomerActivityOn(LocalDate.now());
        String ref = "UNCLAIMED_RESTORED:" + i.getId();
        book.apply(a, new SavingsBook.Event("SAVINGS_UNCLAIMED_RESTORED", "Unclaimed balance restored (" + run.getRunNo() + ") to", Channel.SYSTEM, LocalDate.now(), run.getRunNo(), ref, null, ctx.userId()),
                List.of(new SavingsBook.Leg(TransactionType.UNCLAIMED_TRANSFER, Direction.CREDIT, i.getAmount(), "Restored: " + reason.trim())),
                List.of(book.debit(a, UNCLAIMED_PAYABLE, i.getAmount()), book.credit(a, book.gl(v, GlRole.SAVINGS_CONTROL), i.getAmount())));
        accountRepository.save(a);
        i.setStatus(UnclaimedItem.Status.RESTORED);
        i.setNote(reason.trim());
        return itemRepository.save(i);
    }

    @Transactional(readOnly = true)
    public List<UnclaimedRun> runs(AuthContext ctx) {
        return runRepository.findByTenantIdOrderByCreatedAtDesc(requireTenant(ctx));
    }

    @Transactional(readOnly = true)
    public RunView get(UUID runId, AuthContext ctx) {
        return view(find(runId, ctx));
    }

    // ---------------------------------------------------------------- reconciliation: transferred and not yet remitted

    @Override
    public String name() {
        return "Unclaimed balances payable";
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId) {
        Map<String, BigDecimal> out = new TreeMap<>();
        for (UnclaimedRun run : runRepository.findByTenantIdOrderByCreatedAtDesc(tenantId)) {
            if (run.getStatus() != UnclaimedRun.Status.TRANSFERRED) continue;
            for (UnclaimedItem i : itemRepository.findByRunIdOrderByAccountNo(run.getId())) {
                if (i.getStatus() == UnclaimedItem.Status.TRANSFERRED) out.merge(UNCLAIMED_PAYABLE + "|" + i.getCurrency(), i.getAmount(), BigDecimal::add);
            }
        }
        return out;
    }

    @Override
    public boolean debitNormal() {
        return false;
    }

    private RunView view(UnclaimedRun run) {
        List<UnclaimedItem> items = itemRepository.findByRunIdOrderByAccountNo(run.getId());
        Map<String, BigDecimal> included = new TreeMap<>();
        for (UnclaimedItem i : items) {
            if (i.getStatus() != UnclaimedItem.Status.EXCLUDED && i.getStatus() != UnclaimedItem.Status.RESTORED) included.merge(i.getCurrency(), i.getAmount(), BigDecimal::add);
        }
        return new RunView(run, included, items);
    }

    private UnclaimedRun find(UUID id, AuthContext ctx) {
        return runRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Unclaimed-balances run not found", ResponseEnum.NOT_FOUND));
    }

    private static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
