package tz.com.microfinace.accounting.services;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import tz.com.microfinace.accounting.entities.*;
import tz.com.microfinace.accounting.repositories.*;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.tenant.dto.TenantSettingsDto;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** In-memory repositories behind the real ledger services, with the default chart loaded for one institution. */
class AccountingFixture {
    final UUID tenantId = UUID.randomUUID();
    final UUID headOffice = UUID.randomUUID();
    final UUID branch = UUID.randomUUID();
    final AuthContext maker = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    final AuthContext checker = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");

    final Map<UUID, GlAccount> accounts = new LinkedHashMap<>();
    final Map<UUID, JournalEntry> entries = new LinkedHashMap<>();
    final List<JournalLine> lines = new ArrayList<>();
    final Map<String, FiscalPeriod> periods = new TreeMap<>();

    final GlAccountRepository accountRepository = mock(GlAccountRepository.class);
    final JournalEntryRepository entryRepository = mock(JournalEntryRepository.class);
    final JournalLineRepository lineRepository = mock(JournalLineRepository.class);
    final FiscalPeriodRepository periodRepository = mock(FiscalPeriodRepository.class);
    final OrgUnitDirectory orgUnitDirectory = mock(OrgUnitDirectory.class);
    final TenantService tenantService = mock(TenantService.class);
    final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
    Integer fiscalYearStartMonth = 1;

    /** Published mid rates for the tests: currency -> 1 currency in base. */
    final Map<String, BigDecimal> fxToBase = new HashMap<>();
    final tz.com.microfinace.fxReference.services.FxRates fxRates = mock(tz.com.microfinace.fxReference.services.FxRates.class);
    final Ledger ledger = new Ledger(accountRepository, entryRepository, lineRepository, periodRepository, orgUnitDirectory, tenantService, eventPublisher,
            fxRates);
    final ChartServiceImpl chart = new ChartServiceImpl(accountRepository, lineRepository);
    final JournalServiceImpl journals = new JournalServiceImpl(ledger, entryRepository);
    final PostingServiceImpl posting = new PostingServiceImpl(ledger, entryRepository);
    final List<PeriodCloseCheck> closeChecks = new ArrayList<>();
    final PeriodServiceImpl periodsService = new PeriodServiceImpl(periodRepository, entryRepository, lineRepository, accountRepository, ledger,
            tenantService, eventPublisher, closeChecks);
    final ReportServiceImpl reports = new ReportServiceImpl(accountRepository, lineRepository, ledger,
            new BookSettingsService(mock(tz.com.microfinace.accounting.repositories.BookSettingsRepository.class)));

    AccountingFixture() {
        when(tenantService.getSettings(tenantId)).thenAnswer(inv -> new TenantSettingsDto("TZS", null, null, fiscalYearStartMonth, null));

        when(accountRepository.save(any())).thenAnswer(inv -> store(accounts, inv.getArgument(0)));
        when(accountRepository.existsByTenantId(tenantId)).thenAnswer(inv -> !accounts.isEmpty());
        when(accountRepository.findByTenantIdOrderByCode(tenantId)).thenAnswer(inv -> accounts.values().stream()
                .sorted(Comparator.comparing(GlAccount::getCode)).toList());
        when(accountRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(accounts.get(inv.getArgument(0))));
        when(accountRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(accounts.get(inv.getArgument(0))));
        when(accountRepository.findAllById(any())).thenAnswer(inv -> {
            Collection<UUID> ids = inv.getArgument(0);
            return ids.stream().map(accounts::get).filter(Objects::nonNull).toList();
        });
        when(accountRepository.findByTenantIdAndCodeIn(eq(tenantId), any())).thenAnswer(inv -> {
            Collection<String> codes = inv.getArgument(1);
            return accounts.values().stream().filter(a -> codes.contains(a.getCode())).toList();
        });
        when(accountRepository.findByTenantIdAndCodeIgnoreCase(eq(tenantId), any())).thenAnswer(inv -> accounts.values().stream()
                .filter(a -> a.getCode().equalsIgnoreCase(inv.getArgument(1))).findFirst());
        when(accountRepository.existsByTenantIdAndCodeIgnoreCase(eq(tenantId), any())).thenAnswer(inv -> accounts.values().stream()
                .anyMatch(a -> a.getCode().equalsIgnoreCase(inv.getArgument(1))));
        when(accountRepository.existsByTenantIdAndParentIdAndStatus(eq(tenantId), any(), any())).thenAnswer(inv -> accounts.values().stream()
                .anyMatch(a -> inv.getArgument(1).equals(a.getParentId()) && a.getStatus() == inv.getArgument(2)));
        when(accountRepository.findByTenantIdAndSystemAccount(eq(tenantId), any())).thenAnswer(inv -> accounts.values().stream()
                .filter(a -> a.getSystemAccount() == inv.getArgument(1)).findFirst());

        when(entryRepository.save(any())).thenAnswer(inv -> store(entries, inv.getArgument(0)));
        when(entryRepository.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(inv -> Optional.ofNullable(entries.get(inv.getArgument(0))));
        when(entryRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(entries.get(inv.getArgument(0))));
        when(entryRepository.findByTenantIdAndSourceEventId(eq(tenantId), any())).thenAnswer(inv -> entries.values().stream()
                .filter(e -> inv.getArgument(1).equals(e.getSourceEventId())).findFirst());
        when(entryRepository.existsByReversalOfIdAndStatusIn(any(), any())).thenAnswer(inv -> {
            Collection<JournalStatus> statuses = inv.getArgument(1);
            return entries.values().stream().anyMatch(e -> inv.getArgument(0).equals(e.getReversalOfId()) && statuses.contains(e.getStatus()));
        });
        when(entryRepository.existsByTenantIdAndStatusAndBusinessDateBetween(eq(tenantId), any(), any(), any())).thenAnswer(inv -> {
            LocalDate from = inv.getArgument(2), to = inv.getArgument(3);
            return entries.values().stream().anyMatch(e -> e.getStatus() == inv.getArgument(1)
                    && !e.getBusinessDate().isBefore(from) && !e.getBusinessDate().isAfter(to));
        });
        when(entryRepository.search(eq(tenantId), any(), any(), any(), any(), any())).thenAnswer(inv -> {
            JournalStatus status = inv.getArgument(1);
            JournalSource source = inv.getArgument(2);
            LocalDate from = inv.getArgument(3), to = inv.getArgument(4);
            return new PageImpl<>(entries.values().stream().filter(e -> (status == null || e.getStatus() == status)
                    && (source == null || e.getSource() == source) && !e.getBusinessDate().isBefore(from) && !e.getBusinessDate().isAfter(to)).toList());
        });

        when(lineRepository.save(any())).thenAnswer(inv -> {
            JournalLine l = inv.getArgument(0);
            if (l.getId() == null) {
                l.setId(UUID.randomUUID());
                lines.add(l);
            }
            return l;
        });
        when(lineRepository.findByEntryIdOrderByLineNo(any())).thenAnswer(inv -> lines.stream()
                .filter(l -> l.getEntryId().equals(inv.getArgument(0))).sorted(Comparator.comparingInt(JournalLine::getLineNo)).toList());
        when(fxRates.mid(any(), any(), any())).thenAnswer(inv -> {
            String from = inv.getArgument(1), to = inv.getArgument(2);
            if (from.equals(to)) return BigDecimal.ONE;
            BigDecimal r = fxToBase.get(from);
            if (r == null) throw new afriUtils.responses.AfriException("No published " + from + "/" + to + " rate", afriUtils.enums.ResponseEnum.VALIDATION_ERROR);
            return r;
        });
        when(lineRepository.totals(eq(tenantId), any(), any(), any(), any(), any())).thenAnswer(inv -> {
            LocalDate from = inv.getArgument(1), to = inv.getArgument(2);
            Collection<JournalSource> sources = inv.getArgument(3);
            UUID unit = inv.getArgument(4);
            Collection<Book> books = inv.getArgument(5);
            Map<List<Object>, BigDecimal[]> sums = new LinkedHashMap<>();
            for (JournalLine l : lines) {
                JournalEntry e = entries.get(l.getEntryId());
                if (e.getStatus() != JournalStatus.POSTED || !sources.contains(e.getSource()) || !books.contains(e.getBook()) || l.getBusinessDate().isBefore(from)
                        || l.getBusinessDate().isAfter(to) || (unit != null && !unit.equals(l.getOrgUnitId()))) continue;
                BigDecimal[] s = sums.computeIfAbsent(List.of(l.getGlAccountId(), l.getOrgUnitId(), l.getCurrency()),
                        k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO});
                s[0] = s[0].add(l.getBaseDebit());
                s[1] = s[1].add(l.getBaseCredit());
                s[2] = s[2].add(l.getDebit());
                s[3] = s[3].add(l.getCredit());
            }
            return sums.entrySet().stream().map(x -> new AccountTotals((UUID) x.getKey().get(0), (UUID) x.getKey().get(1),
                    (String) x.getKey().get(2), x.getValue()[0], x.getValue()[1], x.getValue()[2], x.getValue()[3])).collect(Collectors.toList());
        });
        when(lineRepository.statementLines(eq(tenantId), any(), any(), any(), any(), any())).thenAnswer(inv -> lines.stream()
                .filter(l -> l.getGlAccountId().equals(inv.getArgument(1)) && entries.get(l.getEntryId()).getStatus() == JournalStatus.POSTED
                        && ((Collection<Book>) inv.getArgument(5)).contains(entries.get(l.getEntryId()).getBook())
                        && !l.getBusinessDate().isBefore(inv.getArgument(2)) && !l.getBusinessDate().isAfter(inv.getArgument(3)))
                .map(l -> new Object[]{l, entries.get(l.getEntryId())}).toList());

        when(periodRepository.save(any())).thenAnswer(inv -> {
            FiscalPeriod p = inv.getArgument(0);
            if (p.getId() == null) p.setId(UUID.randomUUID());
            periods.put(p.getPeriod(), p);
            return p;
        });
        when(periodRepository.findByTenantIdAndPeriod(eq(tenantId), any())).thenAnswer(inv -> Optional.ofNullable(periods.get(inv.getArgument(1))));
        when(periodRepository.findByTenantIdOrderByPeriodDesc(tenantId)).thenAnswer(inv -> {
            List<FiscalPeriod> all = new ArrayList<>(periods.values());
            Collections.reverse(all);
            return all;
        });

        chart.ensureDefaultChart(tenantId, maker.userId());
    }

    /** Posts a balanced entry at once through the posting engine. */
    void post(LocalDate date, String debitCode, String creditCode, String amount, UUID unit) {
        posting.post(new PostingService.Posting(tenantId, UUID.randomUUID().toString(), "TEST", date, "Test posting", null,
                List.of(PostingService.Line.debit(debitCode, unit, new BigDecimal(amount)), PostingService.Line.credit(creditCode, unit, new BigDecimal(amount))),
                maker.userId()));
    }

    /** Like {@link #post} but in one book only (IFRS 9 allowance, regulatory provision). */
    void post(LocalDate date, String debitCode, String creditCode, String amount, UUID unit, Book book) {
        posting.post(new PostingService.Posting(tenantId, UUID.randomUUID().toString(), "TEST", date, "Test posting", null,
                List.of(PostingService.Line.debit(debitCode, unit, new BigDecimal(amount)), PostingService.Line.credit(creditCode, unit, new BigDecimal(amount))),
                maker.userId(), book));
    }

    GlAccount account(String code) {
        return accounts.values().stream().filter(a -> a.getCode().equals(code)).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static <T extends tz.com.microfinace.common.BaseEntity<UUID>> T store(Map<UUID, T> map, T entity) {
        if (entity.getId() == null) entity.setId(UUID.randomUUID());
        if (entity.getCreatedAt() == null) entity.setCreatedAt(java.time.LocalDateTime.now());
        map.put(entity.getId(), entity);
        return entity;
    }
}
