package tz.com.microfinace.consolidation.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.accounting.entities.AccountType;
import tz.com.microfinace.accounting.entities.Book;
import tz.com.microfinace.accounting.entities.FiscalPeriod;
import tz.com.microfinace.accounting.entities.PeriodStatus;
import tz.com.microfinace.accounting.repositories.FiscalPeriodRepository;
import tz.com.microfinace.accounting.repositories.GlAccountRepository;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.ReportService;
import tz.com.microfinace.accounting.services.ReportService.AccountNet;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.consolidation.entities.*;
import tz.com.microfinace.consolidation.repositories.*;
import tz.com.microfinace.consolidation.services.ConsolidationMath.ElimLine;
import tz.com.microfinace.consolidation.services.ConsolidationMath.Net;
import tz.com.microfinace.consolidation.services.ConsolidationMath.Translated;
import tz.com.microfinace.fxReference.services.FxRates;
import tz.com.microfinace.tenant.dto.TenantResponse;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * Multi-entity consolidation and the group close (BP-56, FR-TEN-12, FR-FIN-12). Run by the parent's finance team:
 * <ol>
 * <li>prepare: each entity's three books (IFRS, local GAAP, regulatory) from its one ledger, and whether its month is closed;</li>
 * <li>match inter-company business in the group currency; mismatches beyond the tolerance are resolved (accepted with a
 * reason, or corrected in the entity's books and prepared again);</li>
 * <li>eliminations proposed by one person and approved by another;</li>
 * <li>translate and consolidate (IFRS book) with the translation reserve, goodwill and non-controlling interests;</li>
 * <li>the CFO approves the close: every entity closed, its ledger unchanged since consolidation, not the consolidator.</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConsolidationService {
    private static final JsonMapper JSON = JsonMapper.builder().enable(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final List<String> IC_DEFAULTS = List.of("1340", "1350", "2650", "4700", "5700");

    private final TenantGroupRepository groupRepository;
    private final GroupEntityRepository entityRepository;
    private final IcAccountRepository icAccountRepository;
    private final GroupCloseRepository closeRepository;
    private final IcMatchRepository matchRepository;
    private final EliminationRepository eliminationRepository;
    private final ReportService reportService;
    private final FiscalPeriodRepository periodRepository;
    private final GlAccountRepository glAccountRepository;
    private final GlAccountDirectory glAccounts;
    private final TenantService tenantService;
    private final FxRates fxRates;

    public record GroupRequest(String code, String name, String groupCurrency, BigDecimal matchTolerance) {
    }

    public record InviteRequest(String tenantCode, BigDecimal ownershipPercent) {
    }

    public record IcAccountRequest(UUID tenantId, String accountCode, UUID counterpartyTenantId, IcAccount.Kind kind) {
    }

    public record EquityRateRequest(BigDecimal equityRate, String reason) {
    }

    public record Resolution(boolean accept, String reason) {
    }

    public record GroupView(TenantGroup group, List<GroupEntity> entities, List<IcAccount> icAccounts, List<GroupClose> closes) {
    }

    public record CloseView(GroupClose close, Object entities, Object rates, List<IcMatch> matches, List<EliminationView> eliminations, Object statements) {
    }

    public record EliminationView(Elimination elimination, List<ElimLine> lines) {
    }

    // ---------------------------------------------------------------- the group and its entities (FR-TEN-12)

    @Transactional
    public GroupView create(GroupRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || blank(r.code()) || blank(r.name()) || r.groupCurrency() == null || !r.groupCurrency().matches("[A-Z]{3}")) {
            throw new AfriException("Give the group code, name and currency (ISO 4217)", ResponseEnum.VALIDATION_ERROR);
        }
        String code = r.code().trim().toUpperCase(Locale.ROOT);
        if (groupRepository.existsByCode(code)) throw new AfriException("Group " + code + " exists", ResponseEnum.VALIDATION_ERROR);
        TenantGroup g = new TenantGroup();
        g.setCode(code);
        g.setName(r.name().trim());
        g.setParentTenantId(tenantId);
        g.setGroupCurrency(r.groupCurrency());
        if (r.matchTolerance() != null) {
            if (r.matchTolerance().signum() < 0) throw new AfriException("The tolerance is not negative", ResponseEnum.VALIDATION_ERROR);
            g.setMatchTolerance(r.matchTolerance());
        }
        g.setCreatedBy(ctx.userId());
        groupRepository.save(g);
        GroupEntity parent = entity(g, tenantService.getTenant(tenantId), HUNDRED, true);
        parent.setStatus(GroupEntity.Status.ACTIVE);
        parent.setAcceptedBy(ctx.userId());
        parent.setAcceptedAt(LocalDateTime.now());
        parent.setEquityRate(rate(LocalDate.now(), parent.getBaseCurrency(), g.getGroupCurrency()));
        entityRepository.save(parent);
        IC_DEFAULTS.forEach(c -> glAccounts.ensureDefaultAccount(tenantId, c, ctx.userId()));
        log.info("Group {} ({}) created by tenant {} in {}", code, g.getName(), tenantId, g.getGroupCurrency());
        return view(g);
    }

    @Transactional(readOnly = true)
    public List<GroupView> groups(AuthContext ctx) {
        return groupRepository.findByParentTenantIdOrderByCode(requireTenant(ctx)).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public GroupView get(UUID groupId, AuthContext ctx) {
        return view(group(groupId, ctx));
    }

    /** The entity's own staff accept before its ledger is shared with the group. */
    @Transactional
    public GroupEntity invite(UUID groupId, InviteRequest r, AuthContext ctx) {
        TenantGroup g = group(groupId, ctx);
        if (r == null || blank(r.tenantCode()) || r.ownershipPercent() == null) throw new AfriException("Give the institution code and the ownership", ResponseEnum.VALIDATION_ERROR);
        if (r.ownershipPercent().compareTo(BigDecimal.valueOf(50)) <= 0 || r.ownershipPercent().compareTo(HUNDRED) > 0) {
            throw new AfriException("A subsidiary is controlled: more than 50% up to 100% (associates are not consolidated)", ResponseEnum.VALIDATION_ERROR);
        }
        UUID memberId = tenantService.activeIdByCode(r.tenantCode().trim())
                .orElseThrow(() -> new AfriException("No active institution " + r.tenantCode(), ResponseEnum.NOT_FOUND));
        GroupEntity existing = entityRepository.findByGroupIdAndTenantId(g.getId(), memberId).orElse(null);
        if (existing != null && (existing.getStatus() == GroupEntity.Status.ACTIVE || existing.getStatus() == GroupEntity.Status.INVITED)) {
            throw new AfriException(r.tenantCode() + " is already " + existing.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        GroupEntity e = existing != null ? existing : entity(g, tenantService.getTenant(memberId), r.ownershipPercent(), false);
        e.setOwnershipPercent(r.ownershipPercent());
        e.setStatus(GroupEntity.Status.INVITED);
        e.setCreatedBy(ctx.userId());
        return entityRepository.save(e);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> invitations(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        List<Map<String, Object>> out = new ArrayList<>();
        for (GroupEntity e : entityRepository.findByTenantIdAndStatus(tenantId, GroupEntity.Status.INVITED)) {
            TenantGroup g = groupRepository.findById(e.getGroupId()).orElseThrow();
            out.add(Map.of("invitation", e, "group", g.getCode() + " " + g.getName(), "parent", tenantService.getTenant(g.getParentTenantId()).getLegalName()));
        }
        return out;
    }

    @Transactional
    public GroupEntity respond(UUID invitationId, boolean accept, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        GroupEntity e = entityRepository.findById(invitationId).filter(x -> x.getTenantId().equals(tenantId) && x.getStatus() == GroupEntity.Status.INVITED)
                .orElseThrow(() -> new AfriException("No open invitation", ResponseEnum.NOT_FOUND));
        TenantGroup g = groupRepository.findById(e.getGroupId()).orElseThrow();
        if (!accept) {
            e.setStatus(GroupEntity.Status.DECLINED);
            return entityRepository.save(e);
        }
        e.setStatus(GroupEntity.Status.ACTIVE);
        e.setAcceptedBy(ctx.userId());
        e.setAcceptedAt(LocalDateTime.now());
        e.setEquityRate(rate(LocalDate.now(), e.getBaseCurrency(), g.getGroupCurrency()));
        IC_DEFAULTS.forEach(c -> glAccounts.ensureDefaultAccount(tenantId, c, ctx.userId()));
        log.info("{} joined group {} ({}% owned); its ledger is shared with {}", e.getTenantCode(), g.getCode(), e.getOwnershipPercent(), g.getParentTenantId());
        return entityRepository.save(e);
    }

    /** The historical rate equity is translated at, when it is not the rate on the day the entity joined (e.g. the acquisition date). */
    @Transactional
    public GroupEntity setEquityRate(UUID groupId, UUID entityId, EquityRateRequest r, AuthContext ctx) {
        TenantGroup g = group(groupId, ctx);
        GroupEntity e = entityRepository.findById(entityId).filter(x -> x.getGroupId().equals(g.getId()))
                .orElseThrow(() -> new AfriException("Entity not found", ResponseEnum.NOT_FOUND));
        if (r == null || r.equityRate() == null || r.equityRate().signum() <= 0 || blank(r.reason())) {
            throw new AfriException("Give a positive rate and the reason (e.g. the acquisition date)", ResponseEnum.VALIDATION_ERROR);
        }
        log.info("Equity rate of {} in group {}: {} -> {} by {} ({})", e.getTenantCode(), g.getCode(), e.getEquityRate(), r.equityRate(), ctx.userId(), r.reason());
        e.setEquityRate(r.equityRate());
        return entityRepository.save(e);
    }

    @Transactional
    public IcAccount mapAccount(UUID groupId, IcAccountRequest r, AuthContext ctx) {
        TenantGroup g = group(groupId, ctx);
        if (r == null || r.tenantId() == null || blank(r.accountCode()) || r.counterpartyTenantId() == null || r.kind() == null) {
            throw new AfriException("Give the entity, its account, the counterparty and the kind", ResponseEnum.VALIDATION_ERROR);
        }
        Map<UUID, GroupEntity> active = active(g);
        if (!active.containsKey(r.tenantId()) || !active.containsKey(r.counterpartyTenantId()) || r.tenantId().equals(r.counterpartyTenantId())) {
            throw new AfriException("Both must be different active entities of the group", ResponseEnum.VALIDATION_ERROR);
        }
        String code = r.accountCode().trim().toUpperCase(Locale.ROOT);
        var account = glAccountRepository.findByTenantIdAndCodeIgnoreCase(r.tenantId(), code)
                .orElseThrow(() -> new AfriException(active.get(r.tenantId()).getTenantCode() + " has no account " + code, ResponseEnum.NOT_FOUND));
        AccountType expected = switch (r.kind()) {
            case RECEIVABLE, INVESTMENT -> AccountType.ASSET;
            case PAYABLE -> AccountType.LIABILITY;
            case INCOME -> AccountType.INCOME;
            case EXPENSE -> AccountType.EXPENSE;
            case EQUITY -> AccountType.EQUITY;
        };
        if (account.getType() != expected) throw new AfriException(code + " is " + account.getType() + "; a " + r.kind() + " account is " + expected, ResponseEnum.VALIDATION_ERROR);
        if (r.kind() == IcAccount.Kind.INVESTMENT && !active.get(r.tenantId()).isParent()) {
            throw new AfriException("Investments in subsidiaries are held by the parent", ResponseEnum.VALIDATION_ERROR);
        }
        if (icAccountRepository.existsByGroupIdAndTenantIdAndAccountCode(g.getId(), r.tenantId(), code)) {
            throw new AfriException(code + " is already mapped; use a sub-account per counterparty", ResponseEnum.VALIDATION_ERROR);
        }
        IcAccount a = new IcAccount();
        a.setGroupId(g.getId());
        a.setTenantId(r.tenantId());
        a.setAccountCode(code);
        a.setCounterpartyTenantId(r.counterpartyTenantId());
        a.setKind(r.kind());
        a.setCreatedBy(ctx.userId());
        return icAccountRepository.save(a);
    }

    // ---------------------------------------------------------------- 1 prepare

    @Transactional
    public CloseView prepare(UUID groupId, String period, AuthContext ctx) {
        TenantGroup g = group(groupId, ctx);
        YearMonth ym = month(period);
        if (ym.isAfter(YearMonth.now())) throw new AfriException("The month has not started", ResponseEnum.VALIDATION_ERROR);
        GroupClose c = closeRepository.findByGroupIdAndPeriod(g.getId(), ym.toString()).orElseGet(GroupClose::new);
        if (c.getStatus() == GroupClose.Status.CLOSED) throw new AfriException("The group close of " + ym + " is CLOSED", ResponseEnum.VALIDATION_ERROR);
        if (c.getId() != null) {
            matchRepository.deleteByCloseId(c.getId());
            eliminationRepository.deleteByCloseId(c.getId());
        }
        LocalDate end = ym.atEndOfMonth();
        Map<String, Object> entities = new LinkedHashMap<>(), rates = new LinkedHashMap<>();
        for (GroupEntity e : active(g).values()) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("tenantCode", e.getTenantCode());
            s.put("legalName", e.getLegalName());
            s.put("currency", e.getBaseCurrency());
            s.put("regulator", e.getRegulator());
            s.put("ownershipPercent", e.getOwnershipPercent());
            s.put("periodStatus", periodRepository.findByTenantIdAndPeriod(e.getTenantId(), ym.toString()).map(FiscalPeriod::getStatus).map(Enum::name).orElse("NOT_STARTED"));
            Map<String, Object> books = new LinkedHashMap<>();
            for (Book b : List.of(Book.IFRS, Book.LOCAL_GAAP, Book.REGULATORY)) {
                List<AccountNet> cum = reportService.balances(e.getTenantId(), null, end, b);
                BigDecimal dr = cum.stream().map(AccountNet::net).filter(x -> x.signum() > 0).reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal cr = cum.stream().map(AccountNet::net).filter(x -> x.signum() < 0).reduce(BigDecimal.ZERO, BigDecimal::add).negate();
                BigDecimal profit = reportService.balances(e.getTenantId(), ytdStart(e, ym), end, b).stream().filter(x -> x.type().profitAndLoss())
                        .map(AccountNet::net).reduce(BigDecimal.ZERO, BigDecimal::add).negate();
                books.put(b.name(), Map.of("totalDebit", dr, "totalCredit", cr, "balanced", dr.compareTo(cr) == 0, "profitYtd", profit));
            }
            s.put("books", books);
            s.put("fingerprint", fingerprint(reportService.balances(e.getTenantId(), null, end, Book.IFRS)));
            entities.put(e.getTenantId().toString(), s);
            LocalDate rateDay = end.isAfter(LocalDate.now()) ? LocalDate.now() : end; // a month still running: today's rate
            rates.put(e.getTenantId().toString(), Map.of("currency", e.getBaseCurrency(), "closing", rate(rateDay, e.getBaseCurrency(), g.getGroupCurrency()),
                    "average", average(e, ym, g.getGroupCurrency()), "equity", e.getEquityRate()));
        }
        c.setGroupId(g.getId());
        c.setPeriod(ym.toString());
        c.setStatus(GroupClose.Status.PREPARED);
        c.setPreparedBy(ctx.userId());
        c.setEntities(JSON.writeValueAsString(entities));
        c.setRates(JSON.writeValueAsString(rates));
        c.setEliminationsProposedBy(null);
        c.setEliminationsApprovedBy(null);
        c.setConsolidatedBy(null);
        c.setConsolidatedAt(null);
        c.setStatements(null);
        closeRepository.save(c);
        return closeView(c);
    }

    // ---------------------------------------------------------------- 2 match and resolve

    @Transactional
    public CloseView match(UUID closeId, AuthContext ctx) {
        GroupClose c = close(closeId, ctx);
        requireStatus(c, GroupClose.Status.PREPARED, GroupClose.Status.MATCHED);
        TenantGroup g = groupRepository.findById(c.getGroupId()).orElseThrow();
        matchRepository.deleteByCloseId(c.getId());
        eliminationRepository.deleteByCloseId(c.getId());
        Map<UUID, Translated> t = translateAll(g, c);
        List<IcAccount> map = icAccountRepository.findByGroupId(g.getId());
        Map<UUID, GroupEntity> active = active(g);
        List<IcMatch> out = new ArrayList<>();
        for (UUID a : t.keySet()) {
            for (UUID b : t.keySet()) {
                if (a.equals(b)) continue;
                // A is owed by B / A earns from B: compared with what B shows to A
                BigDecimal receivable = ConsolidationMath.mapped(t.get(a), map, IcAccount.Kind.RECEIVABLE, b);
                BigDecimal payable = ConsolidationMath.mapped(t.get(b), map, IcAccount.Kind.PAYABLE, a).negate();
                if (receivable.signum() != 0 || payable.signum() != 0) out.add(match(c, g, IcMatch.Type.BALANCE, a, b, receivable, payable));
                BigDecimal income = ConsolidationMath.mapped(t.get(a), map, IcAccount.Kind.INCOME, b).negate();
                BigDecimal expense = ConsolidationMath.mapped(t.get(b), map, IcAccount.Kind.EXPENSE, a);
                if (income.signum() != 0 || expense.signum() != 0) out.add(match(c, g, IcMatch.Type.INCOME_EXPENSE, a, b, income, expense));
                if (active.get(a).isParent()) {
                    BigDecimal investment = ConsolidationMath.mapped(t.get(a), map, IcAccount.Kind.INVESTMENT, b);
                    BigDecimal share = ConsolidationMath.mapped(t.get(b), map, IcAccount.Kind.EQUITY, a).negate()
                            .multiply(active.get(b).getOwnershipPercent()).divide(HUNDRED, 2, RoundingMode.HALF_UP);
                    if (investment.signum() != 0 || share.signum() != 0) {
                        IcMatch m = match(c, g, IcMatch.Type.INVESTMENT_EQUITY, a, b, investment, share);
                        m.setStatus(IcMatch.Status.MATCHED); // the difference is goodwill, or a gain on a bargain purchase
                        out.add(m);
                    }
                }
            }
        }
        matchRepository.saveAll(out);
        c.setStatus(GroupClose.Status.MATCHED);
        c.setEliminationsProposedBy(null);
        c.setEliminationsApprovedBy(null);
        closeRepository.save(c);
        log.info("Group {} {}: {} inter-company pair(s), {} mismatch(es)", g.getCode(), c.getPeriod(), out.size(),
                out.stream().filter(m -> m.getStatus() == IcMatch.Status.MISMATCH).count());
        return closeView(c);
    }

    /** A mismatch accepted with a reason (its difference stays visible in the statements), or sent back for correction. */
    @Transactional
    public CloseView resolve(UUID closeId, UUID matchId, Resolution r, AuthContext ctx) {
        GroupClose c = close(closeId, ctx);
        requireStatus(c, GroupClose.Status.MATCHED);
        IcMatch m = matchRepository.findById(matchId).filter(x -> x.getCloseId().equals(c.getId()))
                .orElseThrow(() -> new AfriException("Match not found", ResponseEnum.NOT_FOUND));
        if (m.getStatus() != IcMatch.Status.MISMATCH) throw new AfriException("It is " + m.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (r == null || blank(r.reason())) throw new AfriException("Give the reason", ResponseEnum.VALIDATION_ERROR);
        if (!r.accept()) {
            m.setResolution("to correct in the entities' books: " + r.reason().trim());
            m.setResolvedBy(ctx.userId());
            matchRepository.save(m);
            return closeView(c); // stays a mismatch: correct, then prepare and match again
        }
        m.setStatus(IcMatch.Status.ACCEPTED);
        m.setResolution(r.reason().trim());
        m.setResolvedBy(ctx.userId());
        matchRepository.save(m);
        return closeView(c);
    }

    // ---------------------------------------------------------------- 3 eliminations

    @Transactional
    public CloseView proposeEliminations(UUID closeId, AuthContext ctx) {
        GroupClose c = close(closeId, ctx);
        requireStatus(c, GroupClose.Status.MATCHED);
        List<IcMatch> matches = matchRepository.findByCloseIdOrderByCreatedAt(c.getId());
        long open = matches.stream().filter(m -> m.getStatus() == IcMatch.Status.MISMATCH).count();
        if (open > 0) throw new AfriException(open + " inter-company mismatch(es) to resolve first", ResponseEnum.VALIDATION_ERROR);
        TenantGroup g = groupRepository.findById(c.getGroupId()).orElseThrow();
        Map<UUID, Translated> t = translateAll(g, c);
        List<IcAccount> map = icAccountRepository.findByGroupId(g.getId());
        Map<UUID, GroupEntity> active = active(g);
        eliminationRepository.deleteByCloseId(c.getId());
        UUID parent = active.values().stream().filter(GroupEntity::isParent).map(GroupEntity::getTenantId).findFirst().orElseThrow();
        for (IcMatch m : matches) {
            Map<UUID, List<Net>> sides = new LinkedHashMap<>();
            List<ElimLine> lines;
            String what;
            switch (m.getType()) {
                case BALANCE -> {
                    sides.put(m.getTenantA(), ConsolidationMath.accounts(t.get(m.getTenantA()), map, IcAccount.Kind.RECEIVABLE, m.getTenantB()));
                    sides.put(m.getTenantB(), ConsolidationMath.accounts(t.get(m.getTenantB()), map, IcAccount.Kind.PAYABLE, m.getTenantA()));
                    lines = ConsolidationMath.clear(sides, BigDecimal.ONE, ConsolidationMath.IC_DIFF, parent);
                    what = "Inter-company balance ";
                }
                case INCOME_EXPENSE -> {
                    sides.put(m.getTenantA(), ConsolidationMath.accounts(t.get(m.getTenantA()), map, IcAccount.Kind.INCOME, m.getTenantB()));
                    sides.put(m.getTenantB(), ConsolidationMath.accounts(t.get(m.getTenantB()), map, IcAccount.Kind.EXPENSE, m.getTenantA()));
                    lines = ConsolidationMath.clear(sides, BigDecimal.ONE, ConsolidationMath.IC_DIFF_PL, parent);
                    what = "Inter-company income and charges ";
                }
                default -> {
                    BigDecimal own = active.get(m.getTenantB()).getOwnershipPercent().divide(HUNDRED, MathContext.DECIMAL64);
                    lines = new ArrayList<>(ConsolidationMath.clear(Map.of(m.getTenantA(),
                            ConsolidationMath.accounts(t.get(m.getTenantA()), map, IcAccount.Kind.INVESTMENT, m.getTenantB())), BigDecimal.ONE, ConsolidationMath.GOODWILL, parent));
                    List<ElimLine> equity = ConsolidationMath.clear(Map.of(m.getTenantB(),
                            ConsolidationMath.accounts(t.get(m.getTenantB()), map, IcAccount.Kind.EQUITY, m.getTenantA())), own, ConsolidationMath.GOODWILL, parent);
                    lines = merge(lines, equity);
                    what = "Investment against equity ";
                }
            }
            if (lines.isEmpty()) continue;
            Elimination e = new Elimination();
            e.setCloseId(c.getId());
            e.setMatchId(m.getId());
            e.setDescription(what + code(active, m.getTenantA()) + " / " + code(active, m.getTenantB()) + (m.getStatus() == IcMatch.Status.ACCEPTED
                    ? " (difference " + m.getDifference() + " accepted: " + m.getResolution() + ")" : ""));
            e.setLines(JSON.writeValueAsString(lines));
            e.setCreatedBy(ctx.userId());
            eliminationRepository.save(e);
        }
        c.setEliminationsProposedBy(ctx.userId());
        closeRepository.save(c);
        return closeView(c);
    }

    @Transactional
    public CloseView approveEliminations(UUID closeId, AuthContext ctx) {
        GroupClose c = close(closeId, ctx);
        requireStatus(c, GroupClose.Status.MATCHED);
        if (c.getEliminationsProposedBy() == null) throw new AfriException("Propose the eliminations first", ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(c.getEliminationsProposedBy(), ctx.userId());
        List<Elimination> all = eliminationRepository.findByCloseIdOrderByCreatedAt(c.getId());
        all.forEach(e -> e.setStatus(Elimination.Status.APPROVED));
        eliminationRepository.saveAll(all);
        c.setEliminationsApprovedBy(ctx.userId());
        c.setStatus(GroupClose.Status.ELIMINATIONS_APPROVED);
        closeRepository.save(c);
        return closeView(c);
    }

    // ---------------------------------------------------------------- 4 translate and consolidate

    @Transactional
    public CloseView consolidate(UUID closeId, AuthContext ctx) {
        GroupClose c = close(closeId, ctx);
        requireStatus(c, GroupClose.Status.ELIMINATIONS_APPROVED, GroupClose.Status.CONSOLIDATED);
        TenantGroup g = groupRepository.findById(c.getGroupId()).orElseThrow();
        Map<UUID, GroupEntity> active = active(g);
        Map<UUID, Translated> t = translateAll(g, c);
        // rows: code -> {name, type, per entity, eliminations, total}
        Map<String, Map<String, Object>> rows = new TreeMap<>();
        for (Translated x : t.values()) x.rows().values().forEach(n -> cell(rows, n.code(), n.name(), n.type()).merge(x.code(), n.amount(), BigDecimal::add));
        for (Elimination e : eliminationRepository.findByCloseIdOrderByCreatedAt(c.getId())) {
            for (ElimLine l : lines(e)) cell(rows, l.accountCode(), l.name(), l.type()).merge("eliminations", l.debit().subtract(l.credit()), BigDecimal::add);
        }
        // non-controlling interests: their share of each subsidiary's net assets and result
        BigDecimal nciProfit = BigDecimal.ZERO;
        for (Translated x : t.values()) {
            GroupEntity e = active.get(x.tenantId());
            BigDecimal minority = HUNDRED.subtract(e.getOwnershipPercent()).divide(HUNDRED, MathContext.DECIMAL64);
            if (minority.signum() == 0) continue;
            BigDecimal share = ConsolidationMath.round(x.netAssets().multiply(minority));
            cell(rows, ConsolidationMath.NCI, ConsolidationMath.SYNTHETIC.get(ConsolidationMath.NCI)[0], AccountType.EQUITY).merge("eliminations", share.negate(), BigDecimal::add);
            cell(rows, ConsolidationMath.NCI_TRANSFER, ConsolidationMath.SYNTHETIC.get(ConsolidationMath.NCI_TRANSFER)[0], AccountType.EQUITY).merge("eliminations", share, BigDecimal::add);
            nciProfit = nciProfit.add(ConsolidationMath.round(x.profit().multiply(minority)));
        }
        rows.values().forEach(r -> r.put("total", ((Map<String, BigDecimal>) r.get("cells")).values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)));
        Map<String, Object> statements = statements(g, c, rows, nciProfit, t);
        c.setStatements(JSON.writeValueAsString(statements));
        c.setStatus(GroupClose.Status.CONSOLIDATED);
        c.setConsolidatedBy(ctx.userId());
        c.setConsolidatedAt(LocalDateTime.now());
        closeRepository.save(c);
        log.info("Group {} {} consolidated by {}: total assets {} {}", g.getCode(), c.getPeriod(), ctx.userId(),
                ((Map<?, ?>) statements.get("balanceSheet")).get("totalAssets"), g.getGroupCurrency());
        return closeView(c);
    }

    // ---------------------------------------------------------------- 5 CFO approval

    @Transactional
    public CloseView approveClose(UUID closeId, AuthContext ctx) {
        GroupClose c = close(closeId, ctx);
        requireStatus(c, GroupClose.Status.CONSOLIDATED);
        AccessChangeRequest.requireDifferent(c.getConsolidatedBy(), ctx.userId());
        AccessChangeRequest.requireDifferent(c.getPreparedBy(), ctx.userId());
        TenantGroup g = groupRepository.findById(c.getGroupId()).orElseThrow();
        Map<String, Map<String, Object>> entities = JSON.readValue(c.getEntities(), Map.class);
        LocalDate end = YearMonth.parse(c.getPeriod()).atEndOfMonth();
        List<String> problems = new ArrayList<>();
        for (GroupEntity e : active(g).values()) {
            Map<String, Object> s = entities.get(e.getTenantId().toString());
            if (s == null) {
                problems.add(e.getTenantCode() + " joined after the close was prepared");
                continue;
            }
            PeriodStatus status = periodRepository.findByTenantIdAndPeriod(e.getTenantId(), c.getPeriod()).map(FiscalPeriod::getStatus).orElse(null);
            if (status != PeriodStatus.CLOSED) problems.add(e.getTenantCode() + " has not closed " + c.getPeriod());
            if (!Objects.equals(s.get("fingerprint"), fingerprint(reportService.balances(e.getTenantId(), null, end, Book.IFRS)))) {
                problems.add(e.getTenantCode() + "'s ledger changed since it was prepared");
            }
        }
        if (!problems.isEmpty()) throw new AfriException("The group close cannot be approved: " + String.join("; ", problems) + ". Prepare again.", ResponseEnum.VALIDATION_ERROR);
        c.setStatus(GroupClose.Status.CLOSED);
        c.setClosedBy(ctx.userId());
        c.setClosedAt(LocalDateTime.now());
        closeRepository.save(c);
        log.info("Group {} period {} CLOSED by {}", g.getCode(), c.getPeriod(), ctx.userId());
        return closeView(c);
    }

    @Transactional(readOnly = true)
    public CloseView getClose(UUID closeId, AuthContext ctx) {
        return closeView(close(closeId, ctx));
    }

    // ---------------------------------------------------------------- helpers

    private Map<String, Object> statements(TenantGroup g, GroupClose c, Map<String, Map<String, Object>> rows, BigDecimal nciProfit, Map<UUID, Translated> t) {
        Map<String, Object> bs = new LinkedHashMap<>(), is = new LinkedHashMap<>();
        BigDecimal assets = BigDecimal.ZERO, liabilities = BigDecimal.ZERO, equity = BigDecimal.ZERO, income = BigDecimal.ZERO, expense = BigDecimal.ZERO;
        List<Object> a = new ArrayList<>(), l = new ArrayList<>(), q = new ArrayList<>(), in = new ArrayList<>(), ex = new ArrayList<>();
        for (Map<String, Object> r : rows.values()) {
            BigDecimal total = (BigDecimal) r.get("total");
            if (total.signum() == 0 && ((Map<?, ?>) r.get("cells")).values().stream().allMatch(v -> ((BigDecimal) v).signum() == 0)) continue;
            AccountType type = AccountType.valueOf((String) r.get("type"));
            BigDecimal shown = type.debitNormal() ? total : total.negate();
            Map<String, Object> row = new LinkedHashMap<>(r);
            row.put("amount", shown);
            switch (type) {
                case ASSET -> { a.add(row); assets = assets.add(shown); }
                case LIABILITY -> { l.add(row); liabilities = liabilities.add(shown); }
                case EQUITY -> { q.add(row); equity = equity.add(shown); }
                case INCOME -> { in.add(row); income = income.add(shown); }
                case EXPENSE -> { ex.add(row); expense = expense.add(shown); }
            }
        }
        BigDecimal profit = income.subtract(expense);
        q.add(Map.of("code", "", "name", "Profit for the year to date", "amount", profit));
        bs.put("assets", a);
        bs.put("liabilities", l);
        bs.put("equity", q);
        bs.put("totalAssets", assets);
        bs.put("totalLiabilities", liabilities);
        bs.put("totalEquity", equity.add(profit));
        bs.put("difference", assets.subtract(liabilities).subtract(equity).subtract(profit));
        is.put("income", in);
        is.put("expenses", ex);
        is.put("totalIncome", income);
        is.put("totalExpenses", expense);
        is.put("netProfit", profit);
        is.put("attributableToOwners", profit.subtract(nciProfit));
        is.put("attributableToNonControllingInterests", nciProfit);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("group", g.getCode());
        out.put("period", c.getPeriod());
        out.put("currency", g.getGroupCurrency());
        out.put("book", "IFRS");
        out.put("translationReserveByEntity", t.values().stream().collect(LinkedHashMap::new, (m, x) -> m.put(x.code(), x.cta()), Map::putAll));
        out.put("balanceSheet", bs);
        out.put("incomeStatement", is);
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, BigDecimal> cell(Map<String, Map<String, Object>> rows, String code, String name, AccountType type) {
        Map<String, Object> r = rows.computeIfAbsent(code, k -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", code);
            m.put("name", name);
            m.put("type", type.name());
            m.put("cells", new LinkedHashMap<String, BigDecimal>());
            return m;
        });
        return (Map<String, BigDecimal>) r.get("cells");
    }

    /** Each active entity's IFRS book at the period end, translated at the rates the close was prepared with. */
    private Map<UUID, Translated> translateAll(TenantGroup g, GroupClose c) {
        YearMonth ym = YearMonth.parse(c.getPeriod());
        Map<String, Map<String, Object>> rates = JSON.readValue(c.getRates(), Map.class);
        Map<UUID, Translated> out = new LinkedHashMap<>();
        for (GroupEntity e : active(g).values()) {
            Map<String, Object> r = rates.get(e.getTenantId().toString());
            if (r == null) throw new AfriException(e.getTenantCode() + " joined after the close was prepared: prepare again", ResponseEnum.VALIDATION_ERROR);
            LocalDate end = ym.atEndOfMonth();
            out.put(e.getTenantId(), ConsolidationMath.translate(new ConsolidationMath.MemberInput(e.getTenantId(), e.getTenantCode(), e.getBaseCurrency(),
                    e.getOwnershipPercent().divide(HUNDRED, MathContext.DECIMAL64), dec(r.get("closing")), dec(r.get("average")), dec(r.get("equity")),
                    reportService.balances(e.getTenantId(), null, end, Book.IFRS), reportService.balances(e.getTenantId(), ytdStart(e, ym), end, Book.IFRS))));
        }
        return out;
    }

    private IcMatch match(GroupClose c, TenantGroup g, IcMatch.Type type, UUID a, UUID b, BigDecimal amountA, BigDecimal amountB) {
        IcMatch m = new IcMatch();
        m.setCloseId(c.getId());
        m.setType(type);
        m.setTenantA(a);
        m.setTenantB(b);
        m.setAmountA(amountA);
        m.setAmountB(amountB);
        m.setDifference(amountA.subtract(amountB));
        m.setStatus(m.getDifference().abs().compareTo(g.getMatchTolerance()) <= 0 ? IcMatch.Status.MATCHED : IcMatch.Status.MISMATCH);
        return m;
    }

    /** The investment's and the equity's lines, with one goodwill line for both. */
    private static List<ElimLine> merge(List<ElimLine> a, List<ElimLine> b) {
        List<ElimLine> out = new ArrayList<>();
        BigDecimal goodwill = BigDecimal.ZERO;
        UUID tenant = null;
        for (ElimLine l : concat(a, b)) {
            if (ConsolidationMath.GOODWILL.equals(l.accountCode())) {
                goodwill = goodwill.add(l.debit()).subtract(l.credit());
                tenant = l.tenantId();
            } else {
                out.add(l);
            }
        }
        if (goodwill.signum() > 0) {
            out.add(ConsolidationMath.line(tenant, ConsolidationMath.GOODWILL, ConsolidationMath.SYNTHETIC.get(ConsolidationMath.GOODWILL)[0], AccountType.ASSET, goodwill));
        } else if (goodwill.signum() < 0) {
            out.add(ConsolidationMath.line(tenant, ConsolidationMath.BARGAIN, ConsolidationMath.SYNTHETIC.get(ConsolidationMath.BARGAIN)[0], AccountType.INCOME, goodwill));
        }
        return out;
    }

    private static List<ElimLine> concat(List<ElimLine> a, List<ElimLine> b) {
        List<ElimLine> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    private List<ElimLine> lines(Elimination e) {
        return JSON.readValue(e.getLines(), JSON.getTypeFactory().constructCollectionType(List.class, ElimLine.class));
    }

    private CloseView closeView(GroupClose c) {
        return new CloseView(c, c.getEntities() == null ? null : JSON.readValue(c.getEntities(), Map.class), c.getRates() == null ? null : JSON.readValue(c.getRates(), Map.class),
                matchRepository.findByCloseIdOrderByCreatedAt(c.getId()), eliminationRepository.findByCloseIdOrderByCreatedAt(c.getId()).stream()
                .map(e -> new EliminationView(e, lines(e))).toList(), c.getStatements() == null ? null : JSON.readValue(c.getStatements(), Map.class));
    }

    private GroupView view(TenantGroup g) {
        return new GroupView(g, entityRepository.findByGroupIdOrderByCreatedAt(g.getId()), icAccountRepository.findByGroupId(g.getId()),
                closeRepository.findByGroupIdOrderByPeriodDesc(g.getId()));
    }

    private GroupEntity entity(TenantGroup g, TenantResponse t, BigDecimal ownership, boolean parent) {
        GroupEntity e = new GroupEntity();
        e.setGroupId(g.getId());
        e.setTenantId(t.getId());
        e.setTenantCode(t.getCode());
        e.setLegalName(t.getLegalName());
        e.setCountryCode(t.getCountryCode());
        e.setRegulator(t.getRegulator());
        e.setBaseCurrency(reportService.baseCurrency(t.getId()));
        e.setOwnershipPercent(ownership);
        e.setParent(parent);
        return e;
    }

    private Map<UUID, GroupEntity> active(TenantGroup g) {
        Map<UUID, GroupEntity> out = new LinkedHashMap<>();
        entityRepository.findByGroupIdOrderByCreatedAt(g.getId()).stream().filter(e -> e.getStatus() == GroupEntity.Status.ACTIVE).forEach(e -> out.put(e.getTenantId(), e));
        return out;
    }

    private BigDecimal rate(LocalDate on, String from, String to) {
        return fxRates.mid(on, from, to).setScale(10, RoundingMode.HALF_UP);
    }

    /** The mean of the month-end rates of the year to date (months without a published rate left out). */
    private BigDecimal average(GroupEntity e, YearMonth ym, String to) {
        List<BigDecimal> rates = new ArrayList<>();
        for (YearMonth m = YearMonth.from(ytdStart(e, ym)); !m.isAfter(ym); m = m.plusMonths(1)) {
            try {
                rates.add(fxRates.mid(m.atEndOfMonth().isAfter(LocalDate.now()) ? LocalDate.now() : m.atEndOfMonth(), e.getBaseCurrency(), to));
            } catch (AfriException ex) {
                // no rate that month
            }
        }
        if (rates.isEmpty()) return rate(ym.atEndOfMonth().isAfter(LocalDate.now()) ? LocalDate.now() : ym.atEndOfMonth(), e.getBaseCurrency(), to);
        return rates.stream().reduce(BigDecimal.ZERO, BigDecimal::add).divide(BigDecimal.valueOf(rates.size()), 10, RoundingMode.HALF_UP);
    }

    private LocalDate ytdStart(GroupEntity e, YearMonth ym) {
        Integer startMonth = null;
        try {
            startMonth = tenantService.getSettings(e.getTenantId()).getFiscalYearStartMonth();
        } catch (AfriException ex) {
            // no settings: calendar year
        }
        int sm = startMonth == null ? 1 : startMonth;
        LocalDate start = LocalDate.of(ym.getYear(), sm, 1);
        return start.isAfter(ym.atEndOfMonth()) ? start.minusYears(1) : start;
    }

    private static String fingerprint(List<AccountNet> balances) {
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            for (AccountNet a : balances) d.update((a.code() + "=" + a.net().stripTrailingZeros().toPlainString() + ";").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d.digest());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String code(Map<UUID, GroupEntity> active, UUID tenantId) {
        GroupEntity e = active.get(tenantId);
        return e == null ? tenantId.toString() : e.getTenantCode();
    }

    private static BigDecimal dec(Object o) {
        return o == null ? BigDecimal.ONE : new BigDecimal(o.toString());
    }

    private TenantGroup group(UUID id, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return groupRepository.findById(id).filter(g -> g.getParentTenantId().equals(tenantId))
                .orElseThrow(() -> new AfriException("Group not found (the parent's finance team runs it)", ResponseEnum.NOT_FOUND));
    }

    private GroupClose close(UUID id, AuthContext ctx) {
        GroupClose c = closeRepository.findById(id).orElseThrow(() -> new AfriException("Group close not found", ResponseEnum.NOT_FOUND));
        group(c.getGroupId(), ctx);
        return c;
    }

    private static void requireStatus(GroupClose c, GroupClose.Status... allowed) {
        if (!Arrays.asList(allowed).contains(c.getStatus())) {
            throw new AfriException("The group close is " + c.getStatus() + "; this step needs " + Arrays.toString(allowed), ResponseEnum.VALIDATION_ERROR);
        }
    }

    private static YearMonth month(String period) {
        try {
            return period == null ? YearMonth.now().minusMonths(1) : YearMonth.parse(period.trim());
        } catch (DateTimeParseException e) {
            throw new AfriException("Give the month as yyyy-MM", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
