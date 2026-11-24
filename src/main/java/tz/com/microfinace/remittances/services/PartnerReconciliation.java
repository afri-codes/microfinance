package tz.com.microfinace.remittances.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.eod.services.SubledgerSource;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.remittances.entities.PartnerSettlement;
import tz.com.microfinace.remittances.entities.PartnerStatement;
import tz.com.microfinace.remittances.entities.Remittance;
import tz.com.microfinace.remittances.entities.RemittancePartner;
import tz.com.microfinace.remittances.repositories.PartnerSettlementRepository;
import tz.com.microfinace.remittances.repositories.PartnerStatementRepository;
import tz.com.microfinace.remittances.repositories.RemittancePartnerRepository;
import tz.com.microfinace.remittances.repositories.RemittanceRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * The position with each remittance partner (E-44): what it owes us for inbound remittances paid out here, less what we
 * owe it for outbound ones, less what it paid us, plus what we paid it, all through the partner settlement account
 * (1170). Settlements are recorded by one person and posted by another. A partner's statement is imported and
 * reconciled line by line (by reference: remittances by their reference, settlements by bank reference), our items it
 * lacks are added as breaks, and its closing balance is compared with ours; a second person resolves breaks with a note.
 * The same position reconciles 1170 at end of day.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PartnerReconciliation implements SubledgerSource {
    static final EnumSet<Remittance.Status> INBOUND_ON_ACCOUNT = EnumSet.of(Remittance.Status.HELD_INFORMATION, Remittance.Status.HELD_SCREENING, Remittance.Status.CREDITED);
    static final EnumSet<Remittance.Status> OUTBOUND_ON_ACCOUNT = EnumSet.of(Remittance.Status.SENT, Remittance.Status.PAID);

    private final RemittancePartnerRepository partnerRepository;
    private final RemittanceRepository remittanceRepository;
    private final PartnerSettlementRepository settlementRepository;
    private final PartnerStatementRepository statementRepository;
    private final PostingService postingService;
    private final LoanBook loanBook;

    public record SettlementRequest(UUID partnerId, PartnerSettlement.Direction direction, BigDecimal amount, String currency, LocalDate valueDate, String bankReference) {
    }

    public record StatementLine(LocalDate valueDate, String reference, BigDecimal amount) {
    }

    public record StatementRequest(UUID partnerId, String currency, LocalDate periodFrom, LocalDate periodTo, BigDecimal closingBalance, List<StatementLine> lines) {
    }

    /** One item of our position: the remittance or settlement, its reference, date and effect (+ the partner owes us more). */
    record Item(String kind, String number, String reference, String currency, LocalDate date, BigDecimal amount) {
    }

    // ---------------------------------------------------------------- settlements

    @Transactional
    public PartnerSettlement record(SettlementRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.partnerId() == null || r.direction() == null || r.amount() == null || r.amount().signum() <= 0 || r.currency() == null || r.valueDate() == null
                || r.bankReference() == null || r.bankReference().isBlank()) {
            throw new AfriException("Give the partner, RECEIVED or PAID, a positive amount, the currency, value date and bank reference", ResponseEnum.VALIDATION_ERROR);
        }
        RemittancePartner p = partner(tenantId, r.partnerId());
        if (r.valueDate().isAfter(LocalDate.now())) throw new AfriException("A settlement is recorded once the money moved", ResponseEnum.VALIDATION_ERROR);
        PartnerSettlement s = new PartnerSettlement();
        s.setTenantId(tenantId);
        s.setPartnerId(p.getId());
        s.setDirection(r.direction());
        s.setAmount(r.amount());
        s.setCurrency(r.currency().trim().toUpperCase(Locale.ROOT));
        s.setValueDate(r.valueDate());
        s.setBankReference(r.bankReference().trim());
        s.setPreparedBy(ctx.userId());
        s.setCreatedBy(ctx.userId());
        return settlementRepository.save(s);
    }

    /** By someone other than who recorded it: posted against the bank. */
    @Transactional
    public PartnerSettlement decide(UUID id, boolean approve, AuthContext ctx) {
        PartnerSettlement s = settlementRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Settlement not found", ResponseEnum.NOT_FOUND));
        if (s.getStatus() != PartnerSettlement.Status.PREPARED) throw new AfriException("The settlement is " + s.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(s.getPreparedBy(), ctx.userId());
        s.setDecidedBy(ctx.userId());
        if (!approve) {
            s.setStatus(PartnerSettlement.Status.REJECTED);
            return settlementRepository.save(s);
        }
        RemittancePartner p = partner(s.getTenantId(), s.getPartnerId());
        boolean received = s.getDirection() == PartnerSettlement.Direction.RECEIVED;
        String bank = loanBook.channel(s.getTenantId(), p.getBranchId(), tz.com.microfinace.loans.entities.Channel.BANK, ctx.userId(), received, s.getAmount(), s.getCurrency()).accountCode();
        List<PostingService.Line> lines = received
                ? List.of(PostingService.Line.debit(bank, p.getBranchId(), s.getAmount()), PostingService.Line.credit(p.getSettlementAccount(), p.getBranchId(), s.getAmount()))
                : List.of(PostingService.Line.debit(p.getSettlementAccount(), p.getBranchId(), s.getAmount()), PostingService.Line.credit(bank, p.getBranchId(), s.getAmount()));
        s.setJournalEntryId(postingService.post(new PostingService.Posting(s.getTenantId(), "PARTNER_SETTLEMENT:" + s.getId(), "REMITTANCE_PARTNER_SETTLED", s.getValueDate(),
                (received ? "Received from " : "Paid to ") + p.getName() + " (" + s.getBankReference() + ")", s.getCurrency(), lines, ctx.userId())).getId());
        s.setStatus(PartnerSettlement.Status.POSTED);
        return settlementRepository.save(s);
    }

    @Transactional(readOnly = true)
    public List<PartnerSettlement> settlements(AuthContext ctx) {
        return settlementRepository.findTop200ByTenantIdOrderByCreatedAtDesc(requireTenant(ctx));
    }

    // ---------------------------------------------------------------- the position and statements

    @Transactional(readOnly = true)
    public Map<String, Object> position(UUID partnerId, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        RemittancePartner p = partner(tenantId, partnerId);
        Map<String, BigDecimal> byCurrency = new TreeMap<>();
        for (Item i : items(tenantId, p.getId(), null)) byCurrency.merge(i.currency(), i.amount(), BigDecimal::add);
        return Map.of("partner", p.getName(), "owedByPartner", byCurrency);
    }

    /** Imports the statement and reconciles it; breaks are listed on it. */
    @Transactional
    public PartnerStatement reconcile(StatementRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.partnerId() == null || r.currency() == null || r.periodFrom() == null || r.periodTo() == null || r.closingBalance() == null || r.lines() == null) {
            throw new AfriException("Give the partner, currency, period, closing balance and lines", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.periodFrom().isAfter(r.periodTo())) throw new AfriException("The period starts after it ends", ResponseEnum.VALIDATION_ERROR);
        RemittancePartner p = partner(tenantId, r.partnerId());
        String ccy = r.currency().trim().toUpperCase(Locale.ROOT);
        List<Item> ours = items(tenantId, p.getId(), ccy);
        Map<String, Item> byReference = new HashMap<>();
        for (Item i : ours) byReference.putIfAbsent(i.reference(), i);
        PartnerStatement st = new PartnerStatement();
        st.setTenantId(tenantId);
        st.setPartnerId(p.getId());
        st.setCurrency(ccy);
        st.setPeriodFrom(r.periodFrom());
        st.setPeriodTo(r.periodTo());
        st.setClosingBalance(r.closingBalance());
        st.setImportedBy(ctx.userId());
        st.setCreatedBy(ctx.userId());
        Set<String> seen = new HashSet<>();
        for (StatementLine l : r.lines()) {
            if (l == null || l.reference() == null || l.reference().isBlank() || l.amount() == null) throw new AfriException("Each line needs its reference and amount", ResponseEnum.VALIDATION_ERROR);
            PartnerStatement.Line line = new PartnerStatement.Line();
            line.setSource(PartnerStatement.Line.Source.STATEMENT);
            line.setValueDate(l.valueDate());
            line.setReference(l.reference().trim());
            line.setAmount(l.amount());
            Item mine = byReference.get(line.getReference());
            if (mine == null) {
                line.setMatch(PartnerStatement.Line.Match.UNKNOWN);
            } else {
                seen.add(mine.reference());
                line.setOurAmount(mine.amount());
                line.setMatchedKind(mine.kind());
                line.setMatchedNo(mine.number());
                line.setMatch(mine.amount().compareTo(l.amount()) == 0 ? PartnerStatement.Line.Match.MATCHED : PartnerStatement.Line.Match.AMOUNT_MISMATCH);
            }
            st.getLines().add(line);
        }
        BigDecimal ourBalance = BigDecimal.ZERO;
        for (Item i : ours) {
            if (i.date().isAfter(r.periodTo())) continue;
            ourBalance = ourBalance.add(i.amount());
            if (i.date().isBefore(r.periodFrom()) || seen.contains(i.reference())) continue;
            PartnerStatement.Line line = new PartnerStatement.Line();
            line.setSource(PartnerStatement.Line.Source.OURS);
            line.setValueDate(i.date());
            line.setReference(i.reference());
            line.setAmount(i.amount());
            line.setOurAmount(i.amount());
            line.setMatchedKind(i.kind());
            line.setMatchedNo(i.number());
            line.setMatch(PartnerStatement.Line.Match.MISSING_FROM_STATEMENT);
            st.getLines().add(line);
        }
        st.setOurBalance(ourBalance);
        status(st);
        log.info("PARTNER_STATEMENT {} {} {}..{}: {} line(s), ours {}, theirs {}, {}", p.getName(), ccy, r.periodFrom(), r.periodTo(), r.lines().size(), ourBalance,
                r.closingBalance(), st.getStatus());
        return statementRepository.save(st);
    }

    /** A break explained (a timing difference, a correction asked of the partner) by someone other than who imported it. */
    @Transactional
    public PartnerStatement resolve(UUID statementId, int line, String note, AuthContext ctx) {
        PartnerStatement st = statementRepository.findByIdAndTenantId(statementId, requireTenant(ctx)).orElseThrow(() -> new AfriException("Statement not found", ResponseEnum.NOT_FOUND));
        AccessChangeRequest.requireDifferent(st.getImportedBy(), ctx.userId());
        if (line < 0 || line >= st.getLines().size()) throw new AfriException("No such line", ResponseEnum.NOT_FOUND);
        PartnerStatement.Line l = st.getLines().get(line);
        if (l.getMatch() == PartnerStatement.Line.Match.MATCHED || l.getMatch() == PartnerStatement.Line.Match.RESOLVED) throw new AfriException("The line is " + l.getMatch(), ResponseEnum.VALIDATION_ERROR);
        if (note == null || note.isBlank()) throw new AfriException("Explain the difference", ResponseEnum.VALIDATION_ERROR);
        l.setMatch(PartnerStatement.Line.Match.RESOLVED);
        l.setNote(note.trim());
        l.setResolvedBy(ctx.userId());
        status(st);
        return statementRepository.save(st);
    }

    @Transactional(readOnly = true)
    public List<PartnerStatement> statements(AuthContext ctx) {
        return statementRepository.findTop100ByTenantIdOrderByCreatedAtDesc(requireTenant(ctx));
    }

    /** RECONCILED once every line matched or was explained; a balance difference made of explained breaks is accepted. */
    private static void status(PartnerStatement st) {
        boolean open = st.getLines().stream().anyMatch(l -> l.getMatch() != PartnerStatement.Line.Match.MATCHED && l.getMatch() != PartnerStatement.Line.Match.RESOLVED);
        BigDecimal explained = st.getLines().stream().filter(l -> l.getMatch() == PartnerStatement.Line.Match.RESOLVED)
                .map(l -> switch (l.getSource()) {
                    case OURS -> l.getAmount();                                                         // ours, not on theirs
                    case STATEMENT -> l.getOurAmount() == null ? l.getAmount().negate() : l.getOurAmount().subtract(l.getAmount()); // theirs, not ours / differs
                }).reduce(BigDecimal.ZERO, BigDecimal::add);
        boolean balanced = st.getOurBalance().subtract(st.getClosingBalance()).compareTo(explained) == 0;
        st.setStatus(!open && balanced ? PartnerStatement.Status.RECONCILED : PartnerStatement.Status.BREAKS);
        if (st.getStatus() == PartnerStatement.Status.RECONCILED && st.getReconciledAt() == null) st.setReconciledAt(LocalDateTime.now());
    }

    // ---------------------------------------------------------------- reconciliation of 1170 at end of day

    @Override
    public String name() {
        return "Remittance partner settlement";
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId) {
        Map<String, BigDecimal> out = new TreeMap<>();
        for (RemittancePartner p : partnerRepository.findByTenantIdOrderByName(tenantId)) {
            for (Item i : items(tenantId, p.getId(), null)) out.merge(p.getSettlementAccount() + "|" + i.currency(), i.amount(), BigDecimal::add);
        }
        out.values().removeIf(v -> v.signum() == 0);
        return out;
    }

    @Override
    public boolean debitNormal() {
        return true;
    }

    /** Our items with the partner: inbound on account (+), outbound sent or paid (-), settlements received (-) and paid (+). */
    List<Item> items(UUID tenantId, UUID partnerId, String currency) {
        List<Item> out = new ArrayList<>();
        for (Remittance m : remittanceRepository.findByTenantIdAndPartnerId(tenantId, partnerId)) {
            if (currency != null && !currency.equals(m.getCurrency())) continue;
            LocalDate d = m.getCreatedAt() == null ? LocalDate.now() : m.getCreatedAt().toLocalDate();
            if (m.getDirection() == Remittance.Direction.INBOUND && INBOUND_ON_ACCOUNT.contains(m.getStatus())) {
                out.add(new Item("REMITTANCE", m.getRemittanceNo(), m.getReference(), m.getCurrency(), d, m.getAmount()));
            } else if (m.getDirection() == Remittance.Direction.OUTBOUND && OUTBOUND_ON_ACCOUNT.contains(m.getStatus())) {
                out.add(new Item("REMITTANCE", m.getRemittanceNo(), m.getReference(), m.getCurrency(), d, m.getAmount().negate()));
            }
        }
        for (PartnerSettlement s : settlementRepository.findByTenantIdAndPartnerIdAndStatus(tenantId, partnerId, PartnerSettlement.Status.POSTED)) {
            if (currency != null && !currency.equals(s.getCurrency())) continue;
            BigDecimal effect = s.getDirection() == PartnerSettlement.Direction.RECEIVED ? s.getAmount().negate() : s.getAmount();
            out.add(new Item("SETTLEMENT", s.getBankReference(), s.getBankReference(), s.getCurrency(), s.getValueDate(), effect));
        }
        out.sort(Comparator.comparing(Item::date));
        return out;
    }

    private RemittancePartner partner(UUID tenantId, UUID id) {
        return partnerRepository.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new AfriException("Remittance partner not found", ResponseEnum.NOT_FOUND));
    }

    private static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
