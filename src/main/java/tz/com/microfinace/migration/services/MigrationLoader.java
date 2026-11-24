package tz.com.microfinace.migration.services;

import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.accounting.dto.JournalResponse;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.UserService;
import tz.com.microfinace.customer.dto.CustomerDetail;
import tz.com.microfinace.customer.dto.CustomerRequest;
import tz.com.microfinace.customer.entities.CustomerType;
import tz.com.microfinace.customer.entities.Gender;
import tz.com.microfinace.customer.entities.IdType;
import tz.com.microfinace.customer.entities.OnboardingChannel;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.fieldOps.dto.OrgUnitResponse;
import tz.com.microfinace.fieldOps.services.OrgUnitService;
import tz.com.microfinace.kyc.entities.KycTier;
import tz.com.microfinace.kyc.entities.RiskLevel;
import tz.com.microfinace.kyc.services.KycService;
import tz.com.microfinace.loans.services.LoanImporter;
import tz.com.microfinace.migration.dto.MigrationReport;
import tz.com.microfinace.migration.entities.MigrationBatch;
import tz.com.microfinace.migration.entities.MigrationKind;
import tz.com.microfinace.migration.entities.RowStatus;
import tz.com.microfinace.product.dto.ProductResponse;
import tz.com.microfinace.product.entities.GlRole;
import tz.com.microfinace.product.entities.RepaymentFrequency;
import tz.com.microfinace.product.services.ProductService;
import tz.com.microfinace.savings.services.SavingsImporter;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Loads a batch (BP-01 data migration): customers with their KYC, savings accounts, loans with their schedules, then one
 * opening journal dated the cut-over date. The same load serves the trial run, whose transaction is rolled back, and the
 * cut-over, so the trial checks exactly what the cut-over will do, every business rule and posting included.
 * <p>
 * The journal: each account and loan brings its subledger lines (Cr savings control, Dr loan portfolio, ...); the
 * legacy trial balance is posted as it is for every other account; each branch is balanced on 2440 migration clearing.
 * The trial balance lines of the subledger-owned accounts are compared, not posted, so clearing ends at zero exactly
 * when the subledgers agree with the legacy ledger.
 */
@Component
@RequiredArgsConstructor
public class MigrationLoader {
    public static final String CLEARING = "2440";
    private static final Set<GlRole> SUBLEDGER_ROLES = EnumSet.of(GlRole.SAVINGS_CONTROL, GlRole.INTEREST_PAYABLE, GlRole.LOAN_PORTFOLIO,
            GlRole.INTEREST_RECEIVABLE);

    private final CustomerService customerService;
    private final KycService kycService;
    private final SavingsImporter savingsImporter;
    private final LoanImporter loanImporter;
    private final UserService userService;
    private final OrgUnitService orgUnitService;
    private final ProductService productService;
    private final GlAccountDirectory glAccountDirectory;
    private final PostingService postingService;
    private final TenantService tenantService;
    private final tz.com.microfinace.cash.services.CashDirectory cashDirectory;
    @PersistenceContext
    private EntityManager entityManager;

    public record RowData(UUID id, MigrationKind kind, int rowNo, String legacyRef, Map<String, String> values) {
    }

    public record Outcome(RowStatus status, String error, UUID recordId, String recordNo) {
    }

    public record Result(Map<UUID, Outcome> outcomes, MigrationReport report, UUID journalId) {
        public boolean hasInvalidRows() {
            return outcomes.values().stream().anyMatch(o -> o.status() == RowStatus.INVALID);
        }
    }

    private record Key(String code, UUID branchId, UUID productId) {
    }

    /** Everything one load needs to know and collects. */
    private final class Run {
        final UUID tenantId;
        final LocalDate date;
        final AuthContext ctx;
        final String baseCurrency;
        final Map<String, UUID> branches = new HashMap<>();
        final Map<UUID, String> branchCodes = new HashMap<>();
        final Map<String, ProductResponse> products = new HashMap<>();
        final Set<String> subledgerCodes = new TreeSet<>();
        final Map<UUID, Outcome> outcomes = new LinkedHashMap<>();
        final Map<String, UUID> customers = new HashMap<>();
        final Set<String> failedCustomers = new HashSet<>();
        final Map<Key, BigDecimal> subledger = new LinkedHashMap<>();
        final Map<Key, BigDecimal> trialBalance = new LinkedHashMap<>();
        final List<String> problems = new ArrayList<>();
        int sinceClear;
        BigDecimal tbDebit = BigDecimal.ZERO, tbCredit = BigDecimal.ZERO;
        /** Vault cash per branch from the trial balance: it opens the branch vault too. */
        final Map<UUID, BigDecimal> vaultOpenings = new LinkedHashMap<>();
        int tbLines, screeningHits;

        Run(MigrationBatch batch, AuthContext ctx) {
            this.tenantId = batch.getTenantId();
            this.date = batch.getCutOverDate();
            this.ctx = ctx;
            this.baseCurrency = tenantService.getSettings(tenantId).getBaseCurrency();
            for (OrgUnitResponse u : orgUnitService.getUnits(null, null, ctx)) {
                branches.put(u.getCode().toUpperCase(Locale.ROOT), u.getId());
                branchCodes.put(u.getId(), u.getCode());
            }
            for (ProductResponse p : productService.getProducts(null, null, ctx)) {
                products.put(p.getCode().toUpperCase(Locale.ROOT), p);
                if (p.getCurrentVersionNo() == null) continue;
                Map<GlRole, String> gl = productService.getVersion(p.getId(), p.getCurrentVersionNo(), ctx).getGlMappings();
                if (gl != null) gl.forEach((role, code) -> { if (SUBLEDGER_ROLES.contains(role) && code != null) subledgerCodes.add(code); });
            }
        }

        void ok(RowData r, UUID recordId, String recordNo) {
            outcomes.put(r.id(), new Outcome(RowStatus.VALID, null, recordId, recordNo));
        }

        void fail(RowData r, String error) {
            outcomes.put(r.id(), new Outcome(RowStatus.INVALID, cut(error), null, null));
        }
    }

    public Result load(MigrationBatch batch, List<RowData> rows, AuthContext ctx, boolean commit) {
        Run run = new Run(batch, ctx);
        glAccountDirectory.ensureDefaultAccount(run.tenantId, CLEARING, ctx.userId());
        Map<MigrationKind, List<RowData>> byKind = rows.stream().collect(Collectors.groupingBy(RowData::kind, () -> new EnumMap<>(MigrationKind.class),
                Collectors.toList()));
        byKind.forEach((kind, list) -> rejectDuplicateRefs(run, list));

        for (RowData r : byKind.getOrDefault(MigrationKind.CUSTOMER, List.of())) {
            if (!run.outcomes.containsKey(r.id())) customer(run, r);
            tick(run);
        }
        for (RowData r : byKind.getOrDefault(MigrationKind.SAVINGS_ACCOUNT, List.of())) {
            if (!run.outcomes.containsKey(r.id())) savings(run, r);
            tick(run);
        }
        loans(run, byKind.getOrDefault(MigrationKind.LOAN, List.of()), byKind.getOrDefault(MigrationKind.LOAN_SCHEDULE, List.of()));
        List<RowData> gl = byKind.getOrDefault(MigrationKind.GL_BALANCE, List.of());
        if (gl.isEmpty()) run.problems.add("No trial balance: upload the legacy trial balance as of the cut-over date (GL_BALANCE)");
        for (RowData r : gl) {
            if (!run.outcomes.containsKey(r.id())) glBalance(run, r);
        }

        List<PostingService.Line> journal = journal(run);
        boolean invalid = run.outcomes.values().stream().anyMatch(o -> o.status() == RowStatus.INVALID);
        UUID journalId = null;
        String journalNo = null;
        if (!journal.isEmpty() && !(commit && invalid)) {
            try {
                JournalResponse j = postingService.post(new PostingService.Posting(run.tenantId, "MIGRATION:" + batch.getId(), "DATA_MIGRATION",
                        run.date, "Opening balances migrated: " + batch.getName(), run.baseCurrency, journal, ctx.userId()));
                journalId = j.getId();
                journalNo = j.getEntryNo();
                for (Map.Entry<UUID, BigDecimal> o : run.vaultOpenings.entrySet()) {
                    if (o.getValue().signum() != 0) {
                        cashDirectory.recordVaultOpening(run.tenantId, o.getKey(), run.baseCurrency, o.getValue(), "MIGRATION:" + batch.getId(), ctx.userId());
                    }
                }
            } catch (AfriException e) {
                run.problems.add("The opening journal cannot be posted: " + e.getMessage());
            }
        }
        return new Result(run.outcomes, report(run, rows, journal, commit, journalNo), journalId);
    }

    // ---------------------------------------------------------------- rows

    private void customer(Run run, RowData r) {
        Map<String, String> v = r.values();
        try {
            CustomerType type = enumOf(CustomerType.class, req(v, "type"), "type");
            if (type == CustomerType.JOINT) throw new IllegalArgumentException("joint customers are created on the platform from their holders");
            CustomerRequest c = new CustomerRequest();
            c.setType(type);
            c.setFirstName(v.get("first_name"));
            c.setMiddleName(v.get("middle_name"));
            c.setLastName(v.get("last_name"));
            c.setBusinessName(v.get("business_name"));
            c.setTin(v.get("tin"));
            c.setGender(v.containsKey("gender") ? enumOf(Gender.class, v.get("gender"), "gender") : null);
            c.setDateOfBirth(date(v, "date_of_birth"));
            c.setIdType(v.containsKey("id_type") ? enumOf(IdType.class, v.get("id_type"), "id_type") : null);
            c.setIdNumber(v.get("id_number"));
            c.setPhone(v.get("phone"));
            c.setEmail(v.get("email"));
            c.setPreferredLanguage(v.get("preferred_language"));
            c.setBranchId(branch(run, req(v, "branch_code")));
            c.setOfficerId(v.containsKey("officer_email") ? officer(run, v.get("officer_email")) : null);
            c.setCreatedChannel(OnboardingChannel.MIGRATION);
            c.setDuplicateJustification(v.get("duplicate_justification"));
            KycTier tier = enumOf(KycTier.class, req(v, "kyc_tier"), "kyc_tier");
            RiskLevel risk = v.containsKey("risk_level") ? enumOf(RiskLevel.class, v.get("risk_level"), "risk_level") : RiskLevel.LOW;
            LocalDate review = Optional.ofNullable(date(v, "kyc_next_review")).orElse(run.date.plusYears(1));

            CustomerDetail d = customerService.importCustomer(run.tenantId, c, run.ctx.userId());
            run.screeningHits += kycService.importApproved(run.tenantId, d.getId(), tier, risk, bool(v, "pep"), review, run.ctx.userId());
            run.customers.put(r.legacyRef(), d.getId());
            run.ok(r, d.getId(), d.getCustomerNo());
        } catch (AfriException | IllegalArgumentException | DateTimeParseException e) {
            run.failedCustomers.add(r.legacyRef());
            run.fail(r, message(e));
        }
    }

    private void savings(Run run, RowData r) {
        Map<String, String> v = r.values();
        try {
            SavingsImporter.Imported s = savingsImporter.importAccount(new SavingsImporter.Import(run.tenantId, customer(run, req(v, "customer_ref")),
                    product(run, req(v, "product_code")), v.containsKey("branch_code") ? branch(run, v.get("branch_code")) : null, run.date,
                    money(v, "balance", true), money(v, "accrued_interest", false), date(v, "opened_on"), integer(v, "term_months"),
                    date(v, "maturity_date"), bool(v, "dormant"), date(v, "last_activity_on"), r.legacyRef(), run.ctx.userId()));
            baseCurrency(run, s.currency());
            s.ledgerLines().forEach(l -> add(run.subledger, l));
            run.ok(r, s.accountId(), s.accountNo());
        } catch (AfriException | IllegalArgumentException | DateTimeParseException e) {
            run.fail(r, message(e));
        }
    }

    private void loans(Run run, List<RowData> loans, List<RowData> scheduleRows) {
        Map<String, List<RowData>> schedules = new LinkedHashMap<>();
        Set<String> loanRefs = loans.stream().map(RowData::legacyRef).collect(Collectors.toSet());
        for (RowData s : scheduleRows) {
            if (run.outcomes.containsKey(s.id())) continue;
            if (!loanRefs.contains(s.legacyRef())) run.fail(s, "loan_ref " + s.legacyRef() + " is not in the loan file");
            else schedules.computeIfAbsent(s.legacyRef(), k -> new ArrayList<>()).add(s);
        }
        for (RowData r : loans) {
            List<RowData> lines = schedules.getOrDefault(r.legacyRef(), List.of());
            if (run.outcomes.containsKey(r.id())) {
                lines.forEach(s -> run.fail(s, "the loan " + r.legacyRef() + " is not loaded (see its row)"));
                continue;
            }
            Map<String, String> v = r.values();
            try {
                List<LoanImporter.Instalment> schedule = new ArrayList<>();
                for (RowData s : lines) {
                    try {
                        schedule.add(instalment(s.values()));
                    } catch (IllegalArgumentException | DateTimeParseException e) {
                        run.fail(s, message(e));
                        throw new IllegalArgumentException("schedule line " + s.rowNo() + ": " + message(e));
                    }
                }
                LoanImporter.Imported l = loanImporter.importLoan(new LoanImporter.Import(run.tenantId, customer(run, req(v, "customer_ref")),
                        product(run, req(v, "product_code")), v.containsKey("branch_code") ? branch(run, v.get("branch_code")) : null,
                        v.containsKey("officer_email") ? officer(run, v.get("officer_email")) : null, money(v, "principal", true),
                        decimal(v, "rate", true), Optional.ofNullable(integer(v, "tenure")).orElseThrow(() -> new IllegalArgumentException("tenure is required")),
                        enumOf(RepaymentFrequency.class, req(v, "frequency"), "frequency"), date(v, "disbursed_on"), run.date, schedule,
                        r.legacyRef(), run.ctx.userId()));
                baseCurrency(run, l.currency());
                l.ledgerLines().forEach(x -> add(run.subledger, x));
                run.ok(r, l.loanId(), l.loanNo());
                lines.forEach(s -> run.ok(s, l.loanId(), l.loanNo()));
                tick(run);
            } catch (AfriException | IllegalArgumentException | DateTimeParseException e) {
                run.fail(r, message(e));
                lines.stream().filter(s -> !run.outcomes.containsKey(s.id())).forEach(s -> run.fail(s, "the loan " + r.legacyRef() + " is not loaded (see its row)"));
            }
        }
    }

    private void glBalance(Run run, RowData r) {
        Map<String, String> v = r.values();
        try {
            String code = req(v, "account_code").toUpperCase(Locale.ROOT);
            if (code.equals(CLEARING)) throw new IllegalArgumentException(CLEARING + " is the migration clearing account and cannot be migrated");
            glAccountDirectory.postingProblem(run.tenantId, code, null).ifPresent(p -> { throw new IllegalArgumentException(p); });
            UUID branchId = branch(run, req(v, "branch_code"));
            BigDecimal debit = money(v, "debit", false), credit = money(v, "credit", false);
            if ((debit.signum() > 0) == (credit.signum() > 0)) throw new IllegalArgumentException("give either a debit or a credit");
            // cash accounts kept by the cash subledger: vault cash opens the branch vault; till cash is counted into the vault first
            if (code.equalsIgnoreCase(cashDirectory.tillAccount(run.tenantId))) {
                throw new IllegalArgumentException(code + " is till cash: count it into the branch vault before cut-over; tills open with floats from the vault");
            }
            if (code.equalsIgnoreCase(cashDirectory.vaultAccount(run.tenantId))) {
                cashDirectory.vaultOpeningProblem(run.tenantId, branchId, run.baseCurrency).ifPresent(p -> { throw new IllegalArgumentException(p); });
                run.vaultOpenings.merge(branchId, debit.subtract(credit), BigDecimal::add);
            }
            run.tbDebit = run.tbDebit.add(debit);
            run.tbCredit = run.tbCredit.add(credit);
            run.tbLines++;
            run.trialBalance.merge(new Key(code, branchId, null), debit.subtract(credit), BigDecimal::add);
            run.ok(r, null, null);
        } catch (AfriException | IllegalArgumentException e) {
            run.fail(r, message(e));
        }
    }

    // ---------------------------------------------------------------- journal and report

    private List<PostingService.Line> journal(Run run) {
        Set<String> owned = new TreeSet<>(run.subledgerCodes);
        run.subledger.keySet().forEach(k -> owned.add(k.code()));
        Map<UUID, BigDecimal> perBranch = new LinkedHashMap<>();
        List<PostingService.Line> lines = new ArrayList<>();
        run.subledger.forEach((k, net) -> {
            lines.add(line(k.code(), k.branchId(), k.productId(), net));
            perBranch.merge(k.branchId(), net, BigDecimal::add);
        });
        run.trialBalance.forEach((k, net) -> {
            if (owned.contains(k.code())) return; // compared with the subledgers in the report, not posted
            lines.add(line(k.code(), k.branchId(), null, net));
            perBranch.merge(k.branchId(), net, BigDecimal::add);
        });
        perBranch.forEach((branch, net) -> lines.add(line(CLEARING, branch, null, net.negate())));
        return lines.stream().filter(Objects::nonNull).toList();
    }

    private MigrationReport report(Run run, List<RowData> rows, List<PostingService.Line> journal, boolean commit, String journalNo) {
        Map<String, MigrationReport.Count> counts = new LinkedHashMap<>();
        for (MigrationKind kind : MigrationKind.values()) {
            List<RowData> of = rows.stream().filter(r -> r.kind() == kind).toList();
            int invalid = (int) of.stream().filter(r -> run.outcomes.get(r.id()).status() == RowStatus.INVALID).count();
            counts.put(kind.name(), new MigrationReport.Count(of.size(), of.size() - invalid, invalid));
        }
        Set<String> owned = new TreeSet<>(run.subledgerCodes);
        run.subledger.keySet().forEach(k -> owned.add(k.code()));
        Map<List<Object>, BigDecimal[]> controls = new TreeMap<>(Comparator.comparing((List<Object> k) -> (String) k.get(0))
                .thenComparing(k -> run.branchCodes.getOrDefault((UUID) k.get(1), "")));
        run.trialBalance.forEach((k, net) -> {
            if (owned.contains(k.code())) controls.computeIfAbsent(List.of(k.code(), k.branchId()), x -> zeros())[0] = net;
        });
        run.subledger.forEach((k, net) -> {
            BigDecimal[] c = controls.computeIfAbsent(List.of(k.code(), k.branchId()), x -> zeros());
            c[1] = c[1].add(net);
        });
        List<MigrationReport.Control> control = controls.entrySet().stream().map(e -> new MigrationReport.Control((String) e.getKey().get(0),
                run.branchCodes.get((UUID) e.getKey().get(1)), e.getValue()[0], e.getValue()[1], e.getValue()[1].subtract(e.getValue()[0]))).toList();
        List<MigrationReport.Clearing> clearing = journal.stream().filter(l -> l.accountCode().equals(CLEARING))
                .map(l -> new MigrationReport.Clearing(run.branchCodes.get(l.orgUnitId()), nz(l.debit()).subtract(nz(l.credit())))).toList();

        boolean balanced = run.tbDebit.compareTo(run.tbCredit) == 0;
        if (run.tbLines > 0 && !balanced) {
            run.problems.add("The legacy trial balance does not balance: debits " + run.tbDebit.toPlainString() + ", credits " + run.tbCredit.toPlainString());
        }
        control.stream().filter(c -> c.difference().signum() != 0).forEach(c -> run.problems.add("Account " + c.accountCode() + " at " + c.branchCode()
                + ": the migrated accounts come to " + c.migratedNet().toPlainString() + ", the legacy ledger shows " + c.legacyNet().toPlainString()));
        clearing.stream().filter(c -> c.residual().signum() != 0).forEach(c -> run.problems.add("Branch " + c.branchCode()
                + " would leave " + c.residual().toPlainString() + " on migration clearing " + CLEARING
                + " (see the differences above, or the branch's trial balance lines do not balance)"));
        if (rows.isEmpty()) run.problems.add("Nothing to migrate: upload the files first");
        boolean invalid = counts.values().stream().anyMatch(c -> c.invalid() > 0);
        if (invalid) run.problems.add("Some rows are invalid; fix them and upload the files again");
        return new MigrationReport(commit, LocalDateTime.now(), counts, new MigrationReport.TrialBalance(run.tbDebit, run.tbCredit, balanced, run.tbLines),
                control, clearing, run.screeningHits, List.copyOf(new LinkedHashSet<>(run.problems)), journalNo, run.problems.isEmpty());
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Every row is independent and the load keeps only ids, so the session is written out and emptied every 50 rows.
     * Otherwise it holds every customer, account, loan and instalment created so far and checks them all before each
     * query: the load slows down with the square of its size (a 14,000-line pilot took 17 minutes).
     */
    private void tick(Run run) {
        if (++run.sinceClear < 50) return;
        run.sinceClear = 0;
        entityManager.flush();
        entityManager.clear();
    }

    private void rejectDuplicateRefs(Run run, List<RowData> rows) {
        if (rows.isEmpty() || rows.get(0).kind() == MigrationKind.LOAN_SCHEDULE || rows.get(0).kind() == MigrationKind.GL_BALANCE) return;
        Map<String, Long> seen = rows.stream().filter(r -> r.legacyRef() != null).collect(Collectors.groupingBy(RowData::legacyRef, Collectors.counting()));
        for (RowData r : rows) {
            if (r.legacyRef() == null) run.fail(r, "legacy_ref is required");
            else if (seen.get(r.legacyRef()) > 1) run.fail(r, "legacy_ref " + r.legacyRef() + " appears more than once in the file");
        }
        if (rows.get(0).kind() == MigrationKind.CUSTOMER) {
            rows.stream().filter(r -> run.outcomes.containsKey(r.id()) && r.legacyRef() != null).forEach(r -> run.failedCustomers.add(r.legacyRef()));
        }
    }

    private UUID customer(Run run, String ref) {
        UUID id = run.customers.get(ref);
        if (id != null) return id;
        if (run.failedCustomers.contains(ref)) throw new IllegalArgumentException("the customer " + ref + " is not loaded (see its row)");
        return customerService.idByNumber(run.tenantId, ref)
                .orElseThrow(() -> new IllegalArgumentException("customer_ref " + ref + " is neither in the customer file nor a customer number"));
    }

    private UUID product(Run run, String code) {
        ProductResponse p = run.products.get(code.toUpperCase(Locale.ROOT));
        if (p == null) throw new IllegalArgumentException("no product with code " + code);
        return p.getId();
    }

    private UUID branch(Run run, String code) {
        UUID id = run.branches.get(code.toUpperCase(Locale.ROOT));
        if (id == null) throw new IllegalArgumentException("no branch or office with code " + code);
        return id;
    }

    private UUID officer(Run run, String email) {
        return userService.staffIdByEmail(run.tenantId, email).orElseThrow(() -> new IllegalArgumentException("no approved staff user " + email));
    }

    private void baseCurrency(Run run, String currency) {
        if (run.baseCurrency != null && currency != null && !currency.equals(run.baseCurrency)) {
            throw new IllegalArgumentException("the product is in " + currency + "; only " + run.baseCurrency + " balances can be migrated");
        }
    }

    private LoanImporter.Instalment instalment(Map<String, String> v) {
        return new LoanImporter.Instalment(Optional.ofNullable(integer(v, "number")).orElseThrow(() -> new IllegalArgumentException("number is required")),
                Optional.ofNullable(date(v, "due_date")).orElseThrow(() -> new IllegalArgumentException("due_date is required")),
                money(v, "principal_due", true), money(v, "interest_due", true), money(v, "fee_due", false), money(v, "penalty_due", false),
                money(v, "principal_paid", false), money(v, "interest_paid", false), money(v, "fee_paid", false), money(v, "penalty_paid", false));
    }

    private static void add(Map<Key, BigDecimal> into, PostingService.Line l) {
        BigDecimal net = nz(l.debit()).subtract(nz(l.credit()));
        if (net.signum() != 0) into.merge(new Key(l.accountCode(), l.orgUnitId(), l.productId()), net, BigDecimal::add);
    }

    private static PostingService.Line line(String code, UUID branch, UUID product, BigDecimal net) {
        if (net.signum() == 0) return null;
        return new PostingService.Line(code, branch, net.signum() > 0 ? net : null, net.signum() < 0 ? net.negate() : null, product, null, "Data migration");
    }

    static String req(Map<String, String> v, String name) {
        String s = v.get(name);
        if (s == null || s.isBlank()) throw new IllegalArgumentException(name + " is required");
        return s;
    }

    static LocalDate date(Map<String, String> v, String name) {
        String s = v.get(name);
        if (s == null) return null;
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(name + " '" + s + "' is not a date (yyyy-MM-dd)");
        }
    }

    static BigDecimal money(Map<String, String> v, String name, boolean required) {
        BigDecimal d = decimal(v, name, required);
        if (d.signum() < 0) throw new IllegalArgumentException(name + " cannot be negative");
        return d;
    }

    static BigDecimal decimal(Map<String, String> v, String name, boolean required) {
        String s = v.get(name);
        if (s == null) {
            if (required) throw new IllegalArgumentException(name + " is required");
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(s.replace(",", "").replace("_", ""));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " '" + s + "' is not a number");
        }
    }

    static Integer integer(Map<String, String> v, String name) {
        String s = v.get(name);
        if (s == null) return null;
        try {
            return Integer.valueOf(s);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " '" + s + "' is not a whole number");
        }
    }

    static boolean bool(Map<String, String> v, String name) {
        String s = v.getOrDefault(name, "no").trim().toLowerCase(Locale.ROOT);
        return switch (s) {
            case "yes", "y", "true", "1" -> true;
            case "no", "n", "false", "0" -> false;
            default -> throw new IllegalArgumentException(name + " must be yes or no");
        };
    }

    static <E extends Enum<E>> E enumOf(Class<E> type, String value, String name) {
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT).replace(' ', '_'));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(name + " '" + value + "' must be one of " + Arrays.toString(type.getEnumConstants()));
        }
    }

    private static BigDecimal[] zeros() {
        return new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO};
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static String message(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private static String cut(String s) {
        return s == null || s.length() <= 1000 ? s : s.substring(0, 1000);
    }
}
