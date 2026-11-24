package tz.com.microfinace.fieldApp.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.dto.CustomerDetail;
import tz.com.microfinace.customer.dto.CustomerProductView;
import tz.com.microfinace.customer.dto.CustomerRequest;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.delinquency.services.DelinquencyService;
import tz.com.microfinace.documentGeneration.services.OfferSms;
import tz.com.microfinace.fieldApp.entities.*;
import tz.com.microfinace.fieldApp.repositories.*;
import tz.com.microfinace.groups.entities.CustomerGroup;
import tz.com.microfinace.groups.entities.GroupMeeting;
import tz.com.microfinace.groups.services.GroupService;
import tz.com.microfinace.groups.services.MeetingService;
import tz.com.microfinace.loans.dto.ApplicationRequest;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanApplicationService;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.savings.dto.TransactionRequest;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsService;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

import static tz.com.microfinace.fieldApp.services.DeviceService.tenant;

/**
 * Field app sync (FR-FLD-01/02, API spec section 4). Download: the officer's own portfolio (customers, loans with
 * dues, savings accounts, groups, route, collections cases) with a sync token and the time the local copy expires.
 * Upload: an ordered batch of offline operations, each applied once per client id in its own transaction; what
 * cannot be applied as recorded is a conflict for the supervisor, with the server's state. Cash collected for a
 * loan that is already paid or closed is real: it is held in disputed collections (2415) until the supervisor
 * applies it elsewhere or has it refunded.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SyncService {
    static final String DISPUTED = "2415";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> COLLECTIONS = Set.of("REPAYMENT_COLLECTED", "SAVINGS_COLLECTED");

    private final DeviceService devices;
    private final FieldService field;
    private final SyncOperationRepository operationRepository;
    private final FieldDeviceRepository deviceRepository;
    private final FieldVisitRepository visitRepository;
    private final FieldCashEntryRepository cashRepository;
    private final CustomerService customerService;
    private final LoanPortfolio loanPortfolio;
    private final LoanService loanService;
    private final LoanApplicationService applicationService;
    private final SavingsDirectory savingsDirectory;
    private final SavingsService savingsService;
    private final GroupService groupService;
    private final MeetingService meetingService;
    private final DelinquencyService delinquencyService;
    private final PostingService postingService;
    private final GlAccountDirectory glAccounts;
    private final OfferSms sms;
    private final PlatformTransactionManager transactionManager;

    public record Gps(BigDecimal lat, BigDecimal lon) {
    }

    public record Operation(String clientId, String type, OffsetDateTime occurredAt, Gps gps, Map<String, Object> payload) {
    }

    public record UploadRequest(String deviceId, String batchId, List<Operation> operations) {
    }

    public record Result(String clientId, String status, String serverId, String reason, Object serverState) {
    }

    public record UploadResponse(List<Result> results, String nextSyncToken) {
    }

    public record LoanDue(UUID loanId, String loanNo, UUID customerId, String currency, BigDecimal outstanding, LocalDate nextDueDate, BigDecimal nextDueAmount) {
    }

    public record AccountRow(UUID accountId, UUID customerId, String currency, BigDecimal balance) {
    }

    public record GroupRow(UUID groupId, String name, String type, String meetingDay, String meetingPlace, List<UUID> members) {
    }

    public record Download(String syncToken, OffsetDateTime expiresAt, boolean full, String receiptPrefix, long lastReceiptNo, FieldService.CashPosition cash,
                           List<CustomerProductView> customers, List<LoanDue> loans, List<AccountRow> accounts, List<GroupRow> groups, OfficerDay route,
                           List<LoanPortfolio.Overdue> cases) {
    }

    public record Status(String deviceStatus, boolean wipe, LocalDateTime lastSyncAt, String lastSyncToken, long conflicts, OffsetDateTime expiresAt) {
    }

    public record Resolution(String action, UUID loanId, UUID accountId, String note) {
    }

    // ---------------------------------------------------------------- download

    @Transactional
    public Download download(String deviceId, String since, AuthContext ctx) {
        FieldDevice d = devices.requireActive(deviceId, ctx);
        UUID tenantId = d.getTenantId();
        LocalDateTime sinceAt = since == null || since.isBlank() ? null : parse(since);
        List<CustomerProductView> mine = customerService.openByOfficer(tenantId, ctx.userId());
        Set<UUID> customerIds = new HashSet<>(mine.stream().map(CustomerProductView::id).toList());
        List<LoanDue> loans = loanPortfolio.activeSummaries(tenantId, customerIds).stream()
                .map(s -> new LoanDue(s.loanId(), s.loanNo(), s.customerId(), s.currency(), s.outstanding(), s.nextDueDate(), s.nextDueAmount())).toList();
        List<AccountRow> accounts = savingsDirectory.openAccountsOfCustomers(tenantId, customerIds).stream()
                .map(a -> new AccountRow(a.accountId(), a.customerId(), a.currency(), a.balance())).toList();
        List<GroupRow> groups = new ArrayList<>();
        for (CustomerGroup g : groupService.officerGroups(tenantId, ctx.userId())) {
            groups.add(new GroupRow(g.getId(), g.getName(), g.getType().name(), g.getMeetingDay() == null ? null : g.getMeetingDay().name(), g.getMeetingPlace(),
                    groupService.members(g.getId()).stream().map(m -> m.getCustomerId()).toList()));
        }
        List<LoanPortfolio.Overdue> cases = loanPortfolio.overdueLoans(tenantId).stream().filter(o -> ctx.userId().equals(o.officerId()) || customerIds.contains(o.customerId())).toList();
        String token = OffsetDateTime.now().toString();
        d.setLastSyncAt(LocalDateTime.now());
        d.setLastSyncToken(token.length() > 40 ? token.substring(0, 40) : token);
        deviceRepository.save(d);
        // loans, dues and cash change all the time: always sent whole; the token tells the app when its copy was taken
        return new Download(token, OffsetDateTime.now().plusHours(field.settings(tenantId).getOfflineExpiryHours()), sinceAt == null, d.getReceiptPrefix(),
                d.getLastReceiptNo(), field.position(ctx.userId(), ctx), mine, loans, accounts, groups, field.route(LocalDate.now(), ctx), cases);
    }

    // ---------------------------------------------------------------- upload

    /** Not transactional: each operation commits (or fails) on its own, in the order the app recorded them. */
    public UploadResponse upload(UploadRequest r, AuthContext ctx) {
        if (r == null || r.operations() == null) throw new AfriException("Give the operations", ResponseEnum.VALIDATION_ERROR);
        FieldDevice device = devices.requireActive(r.deviceId(), ctx);
        TransactionTemplate each = new TransactionTemplate(transactionManager);
        each.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        Map<String, String> created = new HashMap<>(); // client id of a customer created in this batch -> server id
        List<Result> results = new ArrayList<>();
        for (Operation op : r.operations()) {
            if (op.clientId() == null || op.clientId().isBlank() || op.type() == null) {
                results.add(new Result(op.clientId(), "REJECTED", null, "MISSING_CLIENT_ID_OR_TYPE", null));
                continue;
            }
            Optional<SyncOperation> done = operationRepository.findByTenantIdAndClientId(device.getTenantId(), op.clientId());
            if (done.isPresent()) { // the app sent it again: the same answer
                SyncOperation s = done.get();
                if (!s.getUserId().equals(ctx.userId())) results.add(new Result(op.clientId(), "REJECTED", null, "CLIENT_ID_USED", null));
                else results.add(result(s));
                if ("CUSTOMER_CREATED".equals(s.getType()) && s.getServerId() != null) created.put(s.getClientId(), s.getServerId());
                continue;
            }
            SyncOperation s;
            try {
                s = each.execute(status -> apply(device, op, created, r.batchId(), ctx));
            } catch (RuntimeException e) {
                // the operation rolled back: record why, in its own transaction
                s = each.execute(status -> save(device, op, r.batchId(), SyncOperation.Status.REJECTED, "INVALID", message(e), null, null, ctx));
            }
            if ("CUSTOMER_CREATED".equals(s.getType()) && s.getServerId() != null) created.put(s.getClientId(), s.getServerId());
            results.add(result(s));
        }
        String token = OffsetDateTime.now().toString();
        return new UploadResponse(results, token);
    }

    private SyncOperation apply(FieldDevice device, Operation op, Map<String, String> created, String batchId, AuthContext ctx) {
        UUID tenantId = device.getTenantId();
        Map<String, Object> p = op.payload() == null ? Map.of() : op.payload();
        LocalDateTime at = op.occurredAt() == null ? LocalDateTime.now() : op.occurredAt().atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        BigDecimal lat = op.gps() == null ? null : op.gps().lat(), lon = op.gps() == null ? null : op.gps().lon();
        switch (op.type()) {
            case "CHECK_IN" -> {
                OfficerDay d = field.checkIn(device.getDeviceId(), lat, lon, ctx);
                return save(device, op, batchId, SyncOperation.Status.APPLIED, null, null, d.getId().toString(), null, ctx);
            }
            case "VISIT_CHECK_IN" -> {
                FieldVisit v = field.visitIn(tenantId, ctx.userId(), new FieldService.VisitRequest(device.getDeviceId(), op.clientId(), uuid(p, "customerId"), uuid(p, "groupId"),
                        lat, lon, null, str(p, "notes"), null), at);
                return save(device, op, batchId, SyncOperation.Status.APPLIED, null, null, v.getId().toString(), null, ctx);
            }
            case "VISIT_CHECK_OUT" -> {
                FieldVisit v = visitRepository.findFirstByTenantIdAndClientId(tenantId, str(p, "visitClientId"))
                        .orElseThrow(() -> new AfriException("The visit's check-in has not been received", ResponseEnum.VALIDATION_ERROR));
                field.visitOut(v, ctx.userId(), new FieldService.VisitRequest(device.getDeviceId(), null, null, null, lat, lon, str(p, "outcome"), str(p, "notes"), null), at);
                return save(device, op, batchId, SyncOperation.Status.APPLIED, null, null, v.getId().toString(), null, ctx);
            }
            case "REPAYMENT_COLLECTED", "SAVINGS_COLLECTED" -> {
                return collect(device, op, p, at, lat, lon, batchId, ctx);
            }
            case "CUSTOMER_CREATED" -> {
                CustomerRequest req = JSON.convertValue(p, CustomerRequest.class);
                try {
                    CustomerDetail c = customerService.createCustomer(req, ctx);
                    return save(device, op, batchId, SyncOperation.Status.APPLIED, null, null, c.getId().toString(), null, ctx);
                } catch (AfriException e) {
                    if (message(e).toLowerCase(Locale.ROOT).contains("duplicate") || message(e).toLowerCase(Locale.ROOT).contains("already")) {
                        return save(device, op, batchId, SyncOperation.Status.CONFLICT, "DUPLICATE_CUSTOMER", message(e), null, null, ctx);
                    }
                    throw e;
                }
            }
            case "APPLICATION_CAPTURED" -> {
                Map<String, Object> body = new HashMap<>(p);
                Object ref = body.remove("customerClientId");
                if (ref != null) {
                    String server = created.get(ref.toString());
                    if (server == null) {
                        return save(device, op, batchId, SyncOperation.Status.CONFLICT, "CUSTOMER_NOT_SYNCED",
                                "The customer " + ref + " was not created on the server", null, null, ctx);
                    }
                    body.put("customerId", server);
                }
                var a = applicationService.create(JSON.convertValue(body, ApplicationRequest.class), ctx);
                return save(device, op, batchId, SyncOperation.Status.APPLIED, null, null, a.getId().toString(), null, ctx);
            }
            case "GROUP_MEETING" -> {
                GroupMeeting m = meetingService.open(uuid(p, "groupId"), p.get("date") == null ? at.toLocalDate() : LocalDate.parse(p.get("date").toString()),
                        GroupMeeting.Kind.REGULAR, ctx);
                MeetingService.RecordRequest rec = JSON.convertValue(Map.of("lines", p.getOrDefault("lines", List.of()), "minutes", p.getOrDefault("minutes", "")),
                        MeetingService.RecordRequest.class);
                meetingService.record(m.getId(), new MeetingService.RecordRequest(rec.lines(), rec.minutes(), null, lat, lon), ctx);
                m = meetingService.submit(m.getId(), ctx);
                return save(device, op, batchId, SyncOperation.Status.APPLIED, null, null, m.getId().toString(), Map.of("handoverTotal", m.getHandoverTotal()), ctx);
            }
            case "COLLECTION_ACTION" -> {
                var a = delinquencyService.act(uuid(p, "caseId"), new DelinquencyService.ActionRequest(
                        JSON.convertValue(p.get("type"), tz.com.microfinace.delinquency.entities.CollectionAction.Type.class),
                        JSON.convertValue(p.get("outcome"), tz.com.microfinace.delinquency.entities.CollectionAction.Outcome.class), str(p, "notes"), lat, lon), ctx);
                return save(device, op, batchId, SyncOperation.Status.APPLIED, null, null, a.getId().toString(), null, ctx);
            }
            default -> {
                return save(device, op, batchId, SyncOperation.Status.REJECTED, "UNKNOWN_TYPE", "Unknown operation " + op.type(), null, null, ctx);
            }
        }
    }

    /**
     * Money the officer took (BP-31 step 5): posted to the loan or account through cash with field officers (1160)
     * when it still fits; otherwise held in disputed collections (Dr 1160, Cr 2415) for the supervisor.
     */
    private SyncOperation collect(FieldDevice device, Operation op, Map<String, Object> p, LocalDateTime at, BigDecimal lat, BigDecimal lon, String batchId,
                                  AuthContext ctx) {
        UUID tenantId = device.getTenantId();
        BigDecimal amount = p.get("amount") == null ? null : new BigDecimal(p.get("amount").toString());
        String receipt = str(p, "receiptNo");
        if (amount == null || amount.signum() <= 0) throw new AfriException("Give the amount collected", ResponseEnum.VALIDATION_ERROR);
        if (receipt != null && cashRepository.existsByTenantIdAndReceiptNo(tenantId, receipt)) {
            return save(device, op, batchId, SyncOperation.Status.CONFLICT, "DUPLICATE_RECEIPT", "Receipt " + receipt + " was already used", null, null, ctx);
        }
        devices.useReceipt(device, receipt);
        glAccounts.ensureDefaultAccount(tenantId, LoanBook.FIELD_CASH, ctx.userId()); // before the first posting through it (older charts)
        boolean loan = "REPAYMENT_COLLECTED".equals(op.type());
        UUID target = uuid(p, loan ? "loanId" : "accountId");
        String key = "FIELD:" + device.getDeviceId() + ":" + op.clientId();
        UUID customerId;
        String currency;
        UUID branch = field.branchOf(tenantId, ctx.userId());
        String problem = null;
        Object state = null;
        if (loan) {
            Optional<LoanPortfolio.LoanSummary> s = loanPortfolio.summary(tenantId, target);
            String status = loanPortfolio.status(tenantId, target).orElse(null);
            customerId = s.map(LoanPortfolio.LoanSummary::customerId).orElse(null);
            currency = s.map(LoanPortfolio.LoanSummary::currency).orElse(field.baseCurrency(tenantId));
            if (s.isEmpty()) problem = "LOAN_NOT_FOUND";
            else if (!"ACTIVE".equals(status)) problem = "LOAN_" + status;
            else if (amount.compareTo(s.get().outstanding()) > 0) problem = "AMOUNT_ABOVE_BALANCE";
            state = s.map(x -> Map.of("loanNo", x.loanNo(), "status", String.valueOf(status), "outstanding", x.outstanding())).orElse(null);
            if (problem == null) {
                problem = inner(() -> loanService.repay(target, new RepaymentRequest(amount, Channel.FIELD_CASH, receipt, "Collected in the field"), key, ctx), "LOAN_REFUSED");
            }
        } else {
            customerId = savingsDirectory.customerOf(tenantId, target);
            currency = savingsDirectory.balance(tenantId, target).map(SavingsDirectory.AccountBalance::currency).orElse(field.baseCurrency(tenantId));
            if (customerId == null) problem = "ACCOUNT_NOT_FOUND";
            if (problem == null) {
                TransactionRequest t = new TransactionRequest();
                t.setAmount(amount);
                t.setChannel(tz.com.microfinace.savings.entities.Channel.FIELD_CASH);
                t.setExternalRef(receipt);
                t.setNarration("Collected in the field");
                problem = inner(() -> savingsService.deposit(target, t, key, ctx), "ACCOUNT_REFUSED");
            }
        }
        if (problem != null) {
            glAccounts.ensureDefaultAccount(tenantId, DISPUTED, ctx.userId());
            postingService.post(new PostingService.Posting(tenantId, "FIELD_DISPUTED:" + op.clientId(), "FIELD_COLLECTION_DISPUTED", LocalDate.now(),
                    "Field collection " + receipt + " held for the supervisor: " + problem, currency, List.of(
                    PostingService.Line.debit(LoanBook.FIELD_CASH, branch, amount), PostingService.Line.credit(DISPUTED, branch, amount)), ctx.userId()));
            field.collected(tenantId, ctx.userId(), branch, currency, FieldCashEntry.Kind.DISPUTED_COLLECTION, amount, customerId, receipt, device.getDeviceId(), at, lat, lon,
                    op.clientId());
            String reason = problem.contains(":") ? problem.substring(0, problem.indexOf(':')) : problem;
            return save(device, op, batchId, SyncOperation.Status.CONFLICT, reason, problem.equals(reason) ? null : problem.substring(reason.length() + 1).trim(), null, state, ctx);
        }
        field.collected(tenantId, ctx.userId(), branch, currency, loan ? FieldCashEntry.Kind.LOAN_COLLECTION : FieldCashEntry.Kind.SAVINGS_COLLECTION, amount, customerId,
                receipt, device.getDeviceId(), at, lat, lon, op.clientId());
        receiptSms(tenantId, customerId, receipt, currency, amount, loan, target);
        return save(device, op, batchId, SyncOperation.Status.APPLIED, null, null, receipt, null, ctx);
    }

    /**
     * Posts in a transaction of its own: a refusal rolls back only that posting, and the collection is then held as
     * disputed in the operation's transaction. Null when it went through.
     */
    private String inner(Runnable posting, String reason) {
        TransactionTemplate t = new TransactionTemplate(transactionManager);
        t.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            t.executeWithoutResult(status -> posting.run());
            return null;
        } catch (AfriException e) {
            String m = message(e);
            return m.startsWith(reason) ? m : reason + ": " + m;
        }
    }

    /** The digital receipt (FR-FLD-04): the customer gets the receipt number and amount by SMS. */
    private void receiptSms(UUID tenantId, UUID customerId, String receipt, String currency, BigDecimal amount, boolean loan, UUID target) {
        try {
            CustomerContactView c = customerService.getContact(tenantId, customerId);
            if (c == null || c.phone() == null || !sms.configured()) return;
            boolean sw = "sw".equals(c.preferredLanguage());
            String what = loan ? loanPortfolio.summary(tenantId, target).map(s -> (sw ? "mkopo " + s.loanNo() + ", salio " : "loan " + s.loanNo() + ", balance ")
                    + currency + " " + String.format("%,.0f", s.outstanding())).orElse(sw ? "mkopo wako" : "your loan") : sw ? "akiba yako" : "your savings";
            sms.send(c.phone(), sw
                    ? "Stakabadhi " + receipt + ": tumepokea " + currency + " " + String.format("%,.0f", amount) + " kwa " + what + "."
                    : "Receipt " + receipt + ": " + currency + " " + String.format("%,.0f", amount) + " received for " + what + ".");
        } catch (RuntimeException e) {
            log.warn("Receipt SMS {} not sent: {}", receipt, e.getMessage());
        }
    }

    // ---------------------------------------------------------------- status and conflicts

    @Transactional(readOnly = true)
    public Status status(String deviceId, AuthContext ctx) {
        FieldDevice d = deviceRepository.findByTenantIdAndDeviceId(tenant(ctx), deviceId == null ? "" : deviceId).orElseThrow(() -> new AfriException("Unknown device", ResponseEnum.NOT_FOUND));
        if (!d.getUserId().equals(ctx.userId())) throw new AfriException("The device is bound to another officer", ResponseEnum.FORBIDDEN);
        OffsetDateTime expires = d.getLastSyncAt() == null ? null
                : d.getLastSyncAt().atZone(ZoneId.systemDefault()).toOffsetDateTime().plusHours(field.settings(d.getTenantId()).getOfflineExpiryHours());
        return new Status(d.getStatus().name(), d.getStatus() == FieldDevice.Status.WIPE_PENDING, d.getLastSyncAt(), d.getLastSyncToken(),
                operationRepository.countByTenantIdAndUserIdAndStatus(d.getTenantId(), ctx.userId(), SyncOperation.Status.CONFLICT), expires);
    }

    @Transactional(readOnly = true)
    public List<SyncOperation> conflicts(AuthContext ctx) {
        return operationRepository.findByTenantIdAndStatusOrderByCreatedAt(tenant(ctx), SyncOperation.Status.CONFLICT);
    }

    /**
     * The supervisor settles a conflict (BP-31 step 6). A disputed collection is applied to another loan or account
     * (the cash goes there through 1160, and 2415 is cleared), or refunded to the customer (Dr 2415, Cr 1160).
     * Other conflicts are closed with a note (e.g. a duplicate customer: use the existing record).
     */
    @Transactional
    public SyncOperation resolve(UUID id, Resolution r, AuthContext ctx) {
        SyncOperation s = operationRepository.findByIdAndTenantId(id, tenant(ctx)).orElseThrow(() -> new AfriException("Operation not found", ResponseEnum.NOT_FOUND));
        if (s.getStatus() != SyncOperation.Status.CONFLICT) throw new AfriException("The operation is " + s.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(s.getUserId(), ctx.userId());
        if (r == null || r.action() == null || r.note() == null || r.note().isBlank()) throw new AfriException("Give the action and a note", ResponseEnum.VALIDATION_ERROR);
        if (COLLECTIONS.contains(s.getType()) && !"DUPLICATE_RECEIPT".equals(s.getReason())) {
            Map<String, Object> p = JSON.readValue(s.getPayload(), Map.class);
            BigDecimal amount = new BigDecimal(p.get("amount").toString());
            String receipt = str(p, "receiptNo");
            UUID branch = field.branchOf(s.getTenantId(), s.getUserId());
            String currency = field.baseCurrency(s.getTenantId());
            String key = "FIELD_RESOLVE:" + s.getId();
            switch (r.action()) {
                case "APPLY_TO_LOAN" -> loanService.repay(r.loanId(), new RepaymentRequest(amount, Channel.FIELD_CASH, receipt, "Disputed field collection applied"), key, ctx);
                case "APPLY_TO_SAVINGS" -> {
                    TransactionRequest t = new TransactionRequest();
                    t.setAmount(amount);
                    t.setChannel(tz.com.microfinace.savings.entities.Channel.FIELD_CASH);
                    t.setExternalRef(receipt);
                    t.setNarration("Disputed field collection applied");
                    savingsService.deposit(r.accountId(), t, key, ctx);
                }
                case "REFUND" -> {
                    FieldCashEntry e = new FieldCashEntry();
                    e.setTenantId(s.getTenantId());
                    e.setOfficerId(s.getUserId());
                    e.setBranchId(branch);
                    e.setCurrency(currency);
                    e.setKind(FieldCashEntry.Kind.REFUND);
                    e.setAmount(amount.negate());
                    e.setOccurredAt(LocalDateTime.now());
                    e.setReference(s.getClientId());
                    e.setCreatedBy(ctx.userId());
                    cashRepository.save(e);
                }
                default -> throw new AfriException("Resolve a disputed collection with APPLY_TO_LOAN, APPLY_TO_SAVINGS or REFUND", ResponseEnum.VALIDATION_ERROR);
            }
            // clear the dispute: Dr 2415; Cr 1160 (the cash went to the loan or account through 1160, or back to the customer)
            postingService.post(new PostingService.Posting(s.getTenantId(), "FIELD_RESOLVED:" + s.getId(), "FIELD_COLLECTION_RESOLVED", LocalDate.now(),
                    "Disputed field collection " + receipt + " " + r.action(), currency, List.of(
                    PostingService.Line.debit(DISPUTED, branch, amount), PostingService.Line.credit(LoanBook.FIELD_CASH, branch, amount)), ctx.userId()));
        } else if (!"CLOSE".equals(r.action())) {
            throw new AfriException("Close this conflict with a note (action CLOSE)", ResponseEnum.VALIDATION_ERROR);
        }
        s.setStatus(SyncOperation.Status.RESOLVED);
        s.setResolvedBy(ctx.userId());
        s.setResolvedAt(LocalDateTime.now());
        s.setResolution(r.action() + ": " + r.note().trim());
        return operationRepository.save(s);
    }

    /** Open disputed collections, per currency, against account 2415 at end of day. */
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> disputedByCurrency(UUID tenantId) {
        Map<String, BigDecimal> out = new TreeMap<>();
        for (SyncOperation s : operationRepository.findByTenantIdAndStatusOrderByCreatedAt(tenantId, SyncOperation.Status.CONFLICT)) {
            if (!COLLECTIONS.contains(s.getType()) || "DUPLICATE_RECEIPT".equals(s.getReason())) continue;
            Map<String, Object> p = JSON.readValue(s.getPayload(), Map.class);
            String ccy = p.get("currency") == null ? field.baseCurrency(tenantId) : p.get("currency").toString();
            out.merge(DISPUTED + "|" + ccy, new BigDecimal(p.get("amount").toString()), BigDecimal::add);
        }
        return out;
    }

    // ---------------------------------------------------------------- helpers

    private SyncOperation save(FieldDevice device, Operation op, String batchId, SyncOperation.Status status, String reason, String detail, String serverId, Object state,
                               AuthContext ctx) {
        SyncOperation s = new SyncOperation();
        s.setTenantId(device.getTenantId());
        s.setUserId(ctx.userId());
        s.setDeviceId(device.getDeviceId());
        s.setBatchId(batchId);
        s.setClientId(op.clientId());
        s.setType(op.type());
        s.setOccurredAt(op.occurredAt() == null ? null : op.occurredAt().atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime());
        s.setLatitude(op.gps() == null ? null : op.gps().lat());
        s.setLongitude(op.gps() == null ? null : op.gps().lon());
        s.setPayload(JSON.writeValueAsString(op.payload() == null ? Map.of() : op.payload()));
        s.setStatus(status);
        s.setReason(reason);
        s.setDetail(detail == null ? null : detail.length() > 1000 ? detail.substring(0, 1000) : detail);
        s.setServerId(serverId);
        s.setServerState(state == null ? null : JSON.writeValueAsString(state));
        s.setCreatedBy(ctx.userId());
        if (status == SyncOperation.Status.CONFLICT) log.warn("FIELD_SYNC_CONFLICT {} {} from {}: {}", op.type(), op.clientId(), device.getDeviceId(), detail);
        return operationRepository.save(s);
    }

    private static Result result(SyncOperation s) {
        Object state = s.getServerState() == null ? null : JSON.readValue(s.getServerState(), Map.class);
        return new Result(s.getClientId(), s.getStatus().name(), s.getServerId(), s.getReason() == null ? null : s.getReason() + (s.getDetail() == null ? "" : ": " + s.getDetail()), state);
    }

    private static String message(Throwable e) {
        String m = e.getMessage();
        if (e instanceof AfriException a && (m == null || m.isBlank())) m = a.toString();
        return m == null ? e.getClass().getSimpleName() : m;
    }

    private static LocalDateTime parse(String token) {
        try {
            return OffsetDateTime.parse(token).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        } catch (RuntimeException e) {
            throw new AfriException("The sync token is not valid; download in full", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private static UUID uuid(Map<String, Object> p, String key) {
        Object v = p.get(key);
        return v == null ? null : UUID.fromString(v.toString());
    }

    private static String str(Map<String, Object> p, String key) {
        Object v = p.get(key);
        return v == null ? null : v.toString();
    }
}
