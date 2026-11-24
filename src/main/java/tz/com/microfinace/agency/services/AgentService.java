package tz.com.microfinace.agency.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.DocumentManagement.services.FileService;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.agency.entities.*;
import tz.com.microfinace.agency.repositories.*;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.auth.services.SecureTokens;
import tz.com.microfinace.auth.services.UserService;
import tz.com.microfinace.cash.services.TellerCash;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.customer.dto.CustomerContactView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.documentGeneration.services.OfferSms;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.loans.dto.LoanTransactionResponse;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.entities.Channel;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanPortfolio;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.savings.dto.TransactionRequest;
import tz.com.microfinace.savings.dto.TransactionResponse;
import tz.com.microfinace.savings.entities.TransactionStatus;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsService;
import tz.com.microfinace.tenant.services.TenantService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;

/**
 * Agent banking (BP-73, FR-FLD-06). An agent manager onboards the agent (KYB document, location, operator, limits,
 * commission) and someone else approves it. The agent's e-float is what the institution owes it (2490): topped up
 * when the agent brings cash to the branch, lowered by every customer cash-in (the customer's account is credited,
 * the agent keeps the cash) and raised by every cash-out. The customer confirms each transaction with a code sent
 * to their phone; the float and the customer's account move in one transaction. Commission accrues per transaction
 * and is paid monthly into the float. Split transactions suspend the agent; unusual hours and low float alert.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentService {
    static final String COMMISSION_EXPENSE = "5450";
    private static final int CODE_MINUTES = 10, MAX_ATTEMPTS = 3;

    private final AgentRepository agentRepository;
    private final AgentTransactionRepository transactionRepository;
    private final AgentFloatEntryRepository floatRepository;
    private final AgentRiskEventRepository riskRepository;
    private final AgentCommissionRepository commissionRepository;
    private final SavingsService savingsService;
    private final SavingsDirectory savingsDirectory;
    private final LoanService loanService;
    private final LoanPortfolio loanPortfolio;
    private final LoanBook loanBook;
    private final PostingService postingService;
    private final GlAccountDirectory glAccounts;
    private final TellerCash tellerCash;
    private final CustomerService customerService;
    private final OrgUnitDirectory orgUnits;
    private final UserService userService;
    private final FileService fileService;
    private final OfferSms sms;
    private final TenantService tenantService;

    public record AgentRequest(String businessName, String registrationNo, String phone, UUID branchId, UUID operatorUserId, BigDecimal latitude,
                               BigDecimal longitude, UUID kybFileId, LocalDate trainedOn, BigDecimal maxFloat, BigDecimal lowFloatAlert,
                               BigDecimal perTransactionLimit, BigDecimal dailyLimit, BigDecimal commissionPercent, BigDecimal commissionMin, BigDecimal commissionMax) {
    }

    public record FloatRequest(BigDecimal amount, Channel channel, String reference) {
    }

    public record TransactionRequestDto(AgentTransaction.Type type, AgentTransaction.Purpose purpose, UUID accountId, UUID loanId, BigDecimal amount) {
    }

    public record AgentView(Agent agent, BigDecimal floatBalance, BigDecimal todayVolume, BigDecimal accruedCommission, List<AgentRiskEvent> riskEvents) {
    }

    // ---------------------------------------------------------------- onboarding

    @Transactional
    public Agent create(AgentRequest r, AuthContext ctx) {
        UUID tenantId = tenant(ctx);
        if (r == null || r.businessName() == null || r.businessName().isBlank() || r.branchId() == null || r.operatorUserId() == null || r.phone() == null) {
            throw new AfriException("Give the business name, phone, branch and operator", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.latitude() == null || r.longitude() == null) throw new AfriException("Record the agent's location (GPS)", ResponseEnum.VALIDATION_ERROR);
        orgUnits.requireOperatingUnit(tenantId, r.branchId());
        userService.getUser(r.operatorUserId(), ctx);
        Agent a = new Agent();
        a.setTenantId(tenantId);
        a.setCode(DocumentNumbers.next("AG", no -> agentRepository.existsByTenantIdAndCode(tenantId, no)));
        a.setCurrency(tenantService.getSettings(tenantId).getBaseCurrency());
        a.setCreatedBy(ctx.userId());
        apply(a, r);
        return agentRepository.save(a);
    }

    @Transactional
    public Agent update(UUID id, AgentRequest r, AuthContext ctx) {
        Agent a = find(id, ctx);
        if (a.getStatus() == Agent.Status.CLOSED) throw new AfriException("The agent is closed", ResponseEnum.VALIDATION_ERROR);
        apply(a, r);
        a.setUpdatedBy(ctx.userId());
        return agentRepository.save(a);
    }

    private void apply(Agent a, AgentRequest r) {
        if (r.businessName() != null) a.setBusinessName(r.businessName().trim());
        if (r.registrationNo() != null) a.setRegistrationNo(r.registrationNo().trim());
        if (r.phone() != null) a.setPhone(r.phone().trim());
        if (r.branchId() != null) a.setBranchId(r.branchId());
        if (r.operatorUserId() != null) a.setOperatorUserId(r.operatorUserId());
        if (r.latitude() != null) a.setLatitude(r.latitude());
        if (r.longitude() != null) a.setLongitude(r.longitude());
        if (r.kybFileId() != null) a.setKybFileId(r.kybFileId());
        if (r.trainedOn() != null) a.setTrainedOn(r.trainedOn());
        a.setMaxFloat(positive(r.maxFloat(), a.getMaxFloat(), "the maximum float"));
        a.setLowFloatAlert(nonNegative(r.lowFloatAlert(), a.getLowFloatAlert(), BigDecimal.ZERO));
        a.setPerTransactionLimit(positive(r.perTransactionLimit(), a.getPerTransactionLimit(), "the limit per transaction"));
        a.setDailyLimit(positive(r.dailyLimit(), a.getDailyLimit(), "the daily limit"));
        a.setCommissionPercent(nonNegative(r.commissionPercent(), a.getCommissionPercent(), new BigDecimal("0.5")));
        a.setCommissionMin(nonNegative(r.commissionMin(), a.getCommissionMin(), BigDecimal.ZERO));
        a.setCommissionMax(nonNegative(r.commissionMax(), a.getCommissionMax(), new BigDecimal("5000")));
        if (a.getDailyLimit().compareTo(a.getPerTransactionLimit()) < 0) throw new AfriException("The daily limit is at least the limit per transaction", ResponseEnum.VALIDATION_ERROR);
    }

    /** Approval (BP-73 step 1): KYB on file, trained; by someone other than who onboarded the agent. */
    @Transactional
    public Agent approve(UUID id, AuthContext ctx) {
        Agent a = find(id, ctx);
        if (a.getStatus() != Agent.Status.PENDING) throw new AfriException("The agent is " + a.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(a.getCreatedBy(), ctx.userId());
        Object file;
        try {
            file = a.getKybFileId() == null ? null : fileService.getFileById(a.getKybFileId().toString(), ctx);
        } catch (RuntimeException e) {
            file = null;
        }
        if (file == null) throw new AfriException("Upload the KYB documents (registration, licence, ID of the owner)", ResponseEnum.VALIDATION_ERROR);
        if (a.getTrainedOn() == null) throw new AfriException("Record the agent's training", ResponseEnum.VALIDATION_ERROR);
        a.setStatus(Agent.Status.ACTIVE);
        a.setApprovedBy(ctx.userId());
        a.setApprovedAt(LocalDateTime.now());
        return agentRepository.save(a);
    }

    @Transactional
    public Agent changeStatus(UUID id, Agent.Status status, String reason, AuthContext ctx) {
        Agent a = find(id, ctx);
        if (reason == null || reason.isBlank()) throw new AfriException("Say why", ResponseEnum.VALIDATION_ERROR);
        if (status == Agent.Status.ACTIVE && a.getStatus() != Agent.Status.SUSPENDED || status == Agent.Status.PENDING || status == null) {
            throw new AfriException("An agent is suspended, re-activated after a suspension, or closed", ResponseEnum.VALIDATION_ERROR);
        }
        if (status == Agent.Status.CLOSED && floatRepository.balance(a.getId()).signum() != 0) throw new AfriException("Pay out the agent's float first", ResponseEnum.VALIDATION_ERROR);
        a.setStatus(status);
        a.setStatusReason(reason.trim());
        a.setUpdatedBy(ctx.userId());
        return agentRepository.save(a);
    }

    @Transactional(readOnly = true)
    public List<Agent> list(AuthContext ctx) {
        return agentRepository.findByTenantIdOrderByCode(tenant(ctx));
    }

    @Transactional
    public AgentView view(UUID id, AuthContext ctx) {
        Agent a = find(id, ctx);
        refreshPending(a, ctx);
        LocalDateTime today = LocalDate.now().atStartOfDay();
        BigDecimal volume = transactionRepository.findByAgentIdAndStatusAndCompletedAtBetween(a.getId(), AgentTransaction.Status.COMPLETED, today, today.plusDays(1)).stream()
                .map(AgentTransaction::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal accrued = transactionRepository.findByAgentIdOrderByCreatedAtDesc(a.getId()).stream()
                .filter(t -> t.getStatus() == AgentTransaction.Status.COMPLETED && t.getCommissionPaidIn() == null && t.getCommission() != null)
                .map(AgentTransaction::getCommission).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new AgentView(a, floatRepository.balance(a.getId()), volume, accrued, riskRepository.findByAgentIdOrderByCreatedAtDesc(a.getId()));
    }

    // ---------------------------------------------------------------- e-float (BP-73 step 2)

    /** The agent brings cash (or a bank transfer) to the branch: Dr till or bank, Cr agent e-float. */
    @Transactional
    public AgentView topUp(UUID id, FloatRequest r, AuthContext ctx) {
        Agent a = active(id, ctx);
        BigDecimal amount = amount(r);
        if (floatRepository.balance(a.getId()).add(amount).compareTo(a.getMaxFloat()) > 0) {
            throw new AfriException("The float would be above the agent's maximum of " + a.getMaxFloat().toPlainString(), ResponseEnum.VALIDATION_ERROR);
        }
        moveFloat(a, r, amount, true, ctx);
        return view(id, ctx);
    }

    /** The agent takes e-float back as cash (rebalancing): Dr agent e-float, Cr till or bank. */
    @Transactional
    public AgentView withdrawFloat(UUID id, FloatRequest r, AuthContext ctx) {
        Agent a = find(id, ctx);
        BigDecimal amount = amount(r);
        if (floatRepository.balance(a.getId()).compareTo(amount) < 0) throw new AfriException("The agent's float is " + floatRepository.balance(a.getId()).toPlainString(), ResponseEnum.VALIDATION_ERROR);
        moveFloat(a, r, amount, false, ctx);
        return view(id, ctx);
    }

    private void moveFloat(Agent a, FloatRequest r, BigDecimal amount, boolean in, AuthContext ctx) {
        if (r.channel() != Channel.CASH && r.channel() != Channel.BANK && r.channel() != Channel.MOBILE_MONEY) throw new AfriException("Use CASH, BANK or MOBILE_MONEY", ResponseEnum.VALIDATION_ERROR);
        if (r.channel() != Channel.CASH && (r.reference() == null || r.reference().isBlank())) throw new AfriException("Give the reference", ResponseEnum.VALIDATION_ERROR);
        if (ctx.userId().equals(a.getOperatorUserId())) throw new AfriException("The agent's float is moved by branch staff, not the agent", ResponseEnum.FORBIDDEN);
        glAccounts.ensureDefaultAccount(a.getTenantId(), LoanBook.AGENT_FLOAT, ctx.userId());
        LoanBook.ChannelLeg leg = loanBook.channel(a.getTenantId(), a.getBranchId(), r.channel(), ctx.userId(), in, amount, a.getCurrency());
        String ref = DocumentNumbers.next("AF", no -> false);
        UUID journal = postingService.post(new PostingService.Posting(a.getTenantId(), "AGENT_FLOAT:" + ref, in ? "AGENT_FLOAT_TOP_UP" : "AGENT_FLOAT_WITHDRAWAL", LocalDate.now(),
                (in ? "E-float top-up " : "E-float paid out ") + a.getCode() + " " + a.getBusinessName(), a.getCurrency(), in
                ? List.of(PostingService.Line.debit(leg.accountCode(), leg.branchId(), amount), PostingService.Line.credit(LoanBook.AGENT_FLOAT, a.getBranchId(), amount))
                : List.of(PostingService.Line.debit(LoanBook.AGENT_FLOAT, a.getBranchId(), amount), PostingService.Line.credit(leg.accountCode(), leg.branchId(), amount)),
                ctx.userId())).getId();
        if (leg.till() != null) tellerCash.record(a.getTenantId(), leg.till(), in, amount, "AGENT_FLOAT:" + ref, "Agent " + a.getCode() + " float", ctx.userId());
        floatEntry(a, in ? AgentFloatEntry.Kind.TOP_UP : AgentFloatEntry.Kind.WITHDRAWAL, in ? amount : amount.negate(), r.reference() != null ? r.reference() : ref, journal, ctx.userId());
    }

    // ---------------------------------------------------------------- customer transactions (BP-73 steps 3 and 4)

    /** The agent's operator starts a transaction; the customer gets a code with the details to confirm it. */
    @Transactional
    public AgentTransaction initiate(UUID agentId, TransactionRequestDto r, AuthContext ctx) {
        Agent a = active(agentId, ctx);
        if (!ctx.userId().equals(a.getOperatorUserId())) throw new AfriException("Only the agent's operator transacts for the agent", ResponseEnum.FORBIDDEN);
        if (r == null || r.type() == null || r.purpose() == null || r.amount() == null || r.amount().signum() <= 0) {
            throw new AfriException("Give the type, purpose and amount", ResponseEnum.VALIDATION_ERROR);
        }
        boolean in = r.type() == AgentTransaction.Type.CASH_IN;
        if (in != (r.purpose() != AgentTransaction.Purpose.SAVINGS_WITHDRAWAL)) throw new AfriException("Cash-in is a deposit or repayment; cash-out is a withdrawal", ResponseEnum.VALIDATION_ERROR);
        if (r.amount().compareTo(a.getPerTransactionLimit()) > 0) {
            throw new AfriException("Above the agent's limit of " + a.getPerTransactionLimit().toPlainString() + " per transaction", ResponseEnum.VALIDATION_ERROR);
        }
        LocalDateTime today = LocalDate.now().atStartOfDay();
        BigDecimal done = transactionRepository.findByAgentIdAndStatusAndCompletedAtBetween(a.getId(), AgentTransaction.Status.COMPLETED, today, today.plusDays(1)).stream()
                .map(AgentTransaction::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (done.add(r.amount()).compareTo(a.getDailyLimit()) > 0) throw new AfriException("Above the agent's daily limit of " + a.getDailyLimit().toPlainString(), ResponseEnum.VALIDATION_ERROR);
        BigDecimal fl = floatRepository.balance(a.getId());
        if (in && fl.compareTo(r.amount()) < 0) throw new AfriException("The agent's e-float (" + fl.toPlainString() + ") does not cover the cash-in; top it up", ResponseEnum.VALIDATION_ERROR);
        if (!in && fl.add(r.amount()).compareTo(a.getMaxFloat()) > 0) throw new AfriException("The cash-out would take the e-float above the maximum; rebalance first", ResponseEnum.VALIDATION_ERROR);
        UUID customerId;
        String what;
        if (r.purpose() == AgentTransaction.Purpose.LOAN_REPAYMENT) {
            LoanPortfolio.LoanSummary s = loanPortfolio.summary(a.getTenantId(), r.loanId()).orElseThrow(() -> new AfriException("Loan not found", ResponseEnum.NOT_FOUND));
            if (!"ACTIVE".equals(loanPortfolio.status(a.getTenantId(), r.loanId()).orElse(""))) throw new AfriException("The loan is not active", ResponseEnum.VALIDATION_ERROR);
            if (r.amount().compareTo(s.outstanding()) > 0) throw new AfriException("The loan's balance is " + s.outstanding().toPlainString(), ResponseEnum.VALIDATION_ERROR);
            customerId = s.customerId();
            what = "loan " + s.loanNo();
        } else {
            customerId = savingsDirectory.customerOf(a.getTenantId(), r.accountId());
            if (customerId == null) throw new AfriException("Account not found", ResponseEnum.NOT_FOUND);
            what = "account ending " + r.accountId().toString().substring(32);
        }
        CustomerContactView c = customerService.getContact(a.getTenantId(), customerId);
        if (c.phone() == null || c.phone().isBlank() || !sms.configured()) throw new AfriException("The customer has no phone to confirm with", ResponseEnum.VALIDATION_ERROR);
        AgentTransaction t = new AgentTransaction();
        t.setTenantId(a.getTenantId());
        t.setAgentId(a.getId());
        t.setTransactionNo(DocumentNumbers.next("AT", no -> transactionRepository.existsByTenantIdAndTransactionNo(a.getTenantId(), no)));
        t.setType(r.type());
        t.setPurpose(r.purpose());
        t.setCustomerId(customerId);
        t.setAccountId(r.accountId());
        t.setLoanId(r.loanId());
        t.setAmount(r.amount());
        t.setCurrency(a.getCurrency());
        String code = SecureTokens.newCode();
        t.setCodeHash(SecureTokens.hash(code));
        t.setCodeSentAt(LocalDateTime.now());
        t.setCreatedBy(ctx.userId());
        t = transactionRepository.save(t);
        String amt = a.getCurrency() + " " + String.format("%,.0f", r.amount());
        sms.send(c.phone(), "sw".equals(c.preferredLanguage())
                ? "Namba " + code + ": " + (in ? "unaweka " : "unatoa ") + amt + (in ? " kwenye " : " kutoka ") + what + " kwa wakala " + a.getBusinessName()
                + " (" + t.getTransactionNo() + "). Usimpe mtu namba hii isipokuwa wakala aliye mbele yako."
                : "Code " + code + ": " + (in ? "pay in " : "withdraw ") + amt + (in ? " to " : " from ") + what + " at agent " + a.getBusinessName() + " ("
                + t.getTransactionNo() + "). Give it only to the agent in front of you.");
        return t;
    }

    /**
     * The customer's code confirms it; the customer's account or loan and the agent's e-float move together:
     * cash-in Dr agent e-float, Cr the account or loan; cash-out Dr the account, Cr agent e-float.
     */
    @Transactional(noRollbackFor = AfriException.class)
    public AgentTransaction confirm(UUID transactionId, String code, AuthContext ctx) {
        AgentTransaction t = transactionRepository.findByIdAndTenantId(transactionId, tenant(ctx)).orElseThrow(() -> new AfriException("Transaction not found", ResponseEnum.NOT_FOUND));
        Agent a = active(t.getAgentId(), ctx);
        if (!ctx.userId().equals(a.getOperatorUserId())) throw new AfriException("Only the agent's operator transacts for the agent", ResponseEnum.FORBIDDEN);
        if (t.getStatus() != AgentTransaction.Status.PENDING_CONFIRMATION) throw new AfriException("The transaction is " + t.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (t.getCodeSentAt().plusMinutes(CODE_MINUTES).isBefore(LocalDateTime.now()) || t.getAttempts() >= MAX_ATTEMPTS) {
            t.setStatus(AgentTransaction.Status.EXPIRED);
            transactionRepository.save(t);
            throw new AfriException("The code has expired; start again", ResponseEnum.VALIDATION_ERROR);
        }
        if (!t.getCodeHash().equals(SecureTokens.hash(code == null ? "" : code.trim()))) {
            t.setAttempts(t.getAttempts() + 1);
            transactionRepository.save(t);
            throw new AfriException("The code is not right", ResponseEnum.VALIDATION_ERROR);
        }
        t.setCodeHash(null);
        glAccounts.ensureDefaultAccount(a.getTenantId(), LoanBook.AGENT_FLOAT, ctx.userId());
        String key = "AGENT:" + t.getId();
        switch (t.getPurpose()) {
            case LOAN_REPAYMENT -> {
                LoanTransactionResponse r = loanService.repay(t.getLoanId(), new RepaymentRequest(t.getAmount(), Channel.AGENT, t.getTransactionNo(), "At agent " + a.getCode()), key, ctx);
                t.setPostedTransactionId(r.getId());
                complete(a, t, ctx);
            }
            case SAVINGS_DEPOSIT, SAVINGS_WITHDRAWAL -> {
                TransactionRequest req = new TransactionRequest();
                req.setAmount(t.getAmount());
                req.setChannel(tz.com.microfinace.savings.entities.Channel.AGENT);
                req.setExternalRef(t.getTransactionNo());
                req.setNarration("At agent " + a.getCode() + " " + a.getBusinessName());
                TransactionResponse r = t.getPurpose() == AgentTransaction.Purpose.SAVINGS_DEPOSIT ? savingsService.deposit(t.getAccountId(), req, key, ctx)
                        : savingsService.withdraw(t.getAccountId(), req, key, ctx);
                t.setPostedTransactionId(r.getId());
                if (r.getStatus() == TransactionStatus.POSTED) complete(a, t, ctx);
                else {
                    t.setStatus(AgentTransaction.Status.PENDING_APPROVAL); // the agent pays out only once the branch approves it
                    t.setFailure("The withdrawal is " + r.getStatus() + " at the institution");
                }
            }
        }
        return transactionRepository.save(t);
    }

    private void complete(Agent a, AgentTransaction t, AuthContext ctx) {
        boolean in = t.getType() == AgentTransaction.Type.CASH_IN;
        floatEntry(a, in ? AgentFloatEntry.Kind.CASH_IN : AgentFloatEntry.Kind.CASH_OUT, in ? t.getAmount().negate() : t.getAmount(), t.getTransactionNo(), null, ctx.userId());
        BigDecimal commission = t.getAmount().multiply(a.getCommissionPercent()).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP)
                .max(a.getCommissionMin()).min(a.getCommissionMax());
        t.setCommission(commission);
        t.setStatus(AgentTransaction.Status.COMPLETED);
        t.setCompletedAt(LocalDateTime.now());
        transactionRepository.save(t);
        receipt(a, t);
        monitor(a, t);
    }

    /** A withdrawal that waited for the branch's approval completes the agent transaction once it is posted. */
    void refreshPending(Agent a, AuthContext ctx) {
        for (AgentTransaction t : transactionRepository.findByTenantIdAndStatus(a.getTenantId(), AgentTransaction.Status.PENDING_APPROVAL)) {
            if (!t.getAgentId().equals(a.getId()) || t.getPostedTransactionId() == null) continue;
            TransactionStatus s = savingsService.getTransaction(t.getPostedTransactionId(), ctx).getStatus();
            if (s == TransactionStatus.POSTED) complete(a, t, ctx);
            else if (s == TransactionStatus.REJECTED || s == TransactionStatus.REVERSED) {
                t.setStatus(AgentTransaction.Status.FAILED);
                t.setFailure("The branch " + s.name().toLowerCase(Locale.ROOT) + " the withdrawal");
                transactionRepository.save(t);
            }
        }
    }

    private void receipt(Agent a, AgentTransaction t) {
        try {
            CustomerContactView c = customerService.getContact(a.getTenantId(), t.getCustomerId());
            String amt = t.getCurrency() + " " + String.format("%,.0f", t.getAmount());
            sms.send(c.phone(), "sw".equals(c.preferredLanguage())
                    ? "Stakabadhi " + t.getTransactionNo() + ": " + (t.getType() == AgentTransaction.Type.CASH_IN ? "umeweka " : "umetoa ") + amt + " kwa wakala " + a.getBusinessName() + "."
                    : "Receipt " + t.getTransactionNo() + ": " + (t.getType() == AgentTransaction.Type.CASH_IN ? "paid in " : "withdrew ") + amt + " at agent " + a.getBusinessName() + ".");
        } catch (RuntimeException e) {
            log.warn("Agent receipt {} not sent: {}", t.getTransactionNo(), e.getMessage());
        }
    }

    /** BP-73 steps 2 and 6: split transactions suspend the agent; unusual hours and low float alert. */
    private void monitor(Agent a, AgentTransaction t) {
        LocalDateTime hourAgo = t.getCompletedAt().minusMinutes(60);
        List<AgentTransaction> recent = transactionRepository.findByAgentIdAndCreatedAtAfterOrderByCreatedAt(a.getId(), hourAgo).stream()
                .filter(x -> x.getStatus() == AgentTransaction.Status.COMPLETED && x.getCustomerId().equals(t.getCustomerId()) && x.getType() == t.getType()).toList();
        BigDecimal total = recent.stream().map(AgentTransaction::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (recent.size() >= 3 && total.compareTo(a.getPerTransactionLimit()) > 0) {
            risk(a, AgentRiskEvent.Kind.SPLIT_TRANSACTIONS, "SPLIT:" + a.getId() + ":" + t.getCustomerId() + ":" + t.getCompletedAt().toLocalDate(),
                    recent.size() + " " + t.getType() + " for one customer within an hour, " + total.toPlainString() + " in all, above the " + a.getPerTransactionLimit().toPlainString()
                            + " limit per transaction (" + String.join(", ", recent.stream().map(AgentTransaction::getTransactionNo).toList()) + ")", true);
        }
        int hour = t.getCompletedAt().getHour();
        if (hour < 6 || hour >= 22) {
            risk(a, AgentRiskEvent.Kind.UNUSUAL_HOURS, "HOURS:" + t.getId(), t.getTransactionNo() + " at " + t.getCompletedAt().toLocalTime().withNano(0), false);
        }
        BigDecimal fl = floatRepository.balance(a.getId());
        if (fl.compareTo(a.getLowFloatAlert()) < 0) {
            boolean fresh = risk(a, AgentRiskEvent.Kind.LOW_FLOAT, "LOWFLOAT:" + a.getId() + ":" + LocalDate.now(), "E-float " + fl.toPlainString() + " below "
                    + a.getLowFloatAlert().toPlainString(), false);
            if (fresh && a.getPhone() != null && sms.configured()) {
                sms.send(a.getPhone(), "Agent " + a.getCode() + ": your e-float is " + a.getCurrency() + " " + String.format("%,.0f", fl) + ". Top it up at the branch to keep serving cash-in.");
            }
        }
    }

    private boolean risk(Agent a, AgentRiskEvent.Kind kind, String key, String detail, boolean suspend) {
        if (riskRepository.existsByTenantIdAndDedupeKey(a.getTenantId(), key)) return false;
        AgentRiskEvent e = new AgentRiskEvent();
        e.setTenantId(a.getTenantId());
        e.setAgentId(a.getId());
        e.setKind(kind);
        e.setDedupeKey(key);
        e.setDetail(detail);
        e.setAction(suspend ? "SUSPENDED" : "ALERTED");
        riskRepository.save(e);
        if (suspend) {
            a.setStatus(Agent.Status.SUSPENDED);
            a.setStatusReason("Fraud alert: " + detail);
            agentRepository.save(a);
        }
        log.warn("AGENT_RISK {} {} {}: {}", kind, a.getCode(), suspend ? "suspended" : "alert", detail);
        return true;
    }

    // ---------------------------------------------------------------- commissions (BP-73 step 5)

    /** Pays each agent its commission for the month into its e-float: Dr agent commissions, Cr agent e-float. Once per agent and month. */
    @Transactional
    public List<AgentCommission> payCommissions(YearMonth month, AuthContext ctx) {
        UUID tenantId = tenant(ctx);
        if (month == null || !month.isBefore(YearMonth.now())) throw new AfriException("Commissions are paid for a month that has ended", ResponseEnum.VALIDATION_ERROR);
        glAccounts.ensureDefaultAccount(tenantId, COMMISSION_EXPENSE, ctx.userId());
        glAccounts.ensureDefaultAccount(tenantId, LoanBook.AGENT_FLOAT, ctx.userId());
        List<AgentCommission> out = new ArrayList<>();
        for (Agent a : agentRepository.findByTenantIdOrderByCode(tenantId)) {
            if (commissionRepository.existsByAgentIdAndMonth(a.getId(), month.toString())) continue;
            List<AgentTransaction> txns = transactionRepository.findByAgentIdAndStatusAndCompletedAtBetween(a.getId(), AgentTransaction.Status.COMPLETED,
                    month.atDay(1).atStartOfDay(), month.plusMonths(1).atDay(1).atStartOfDay()).stream().filter(t -> t.getCommissionPaidIn() == null).toList();
            if (txns.isEmpty()) continue;
            BigDecimal amount = txns.stream().map(AgentTransaction::getCommission).reduce(BigDecimal.ZERO, BigDecimal::add);
            UUID journal = postingService.post(new PostingService.Posting(tenantId, "AGENT_COMMISSION:" + a.getId() + ":" + month, "AGENT_COMMISSION", LocalDate.now(),
                    "Agent commission " + month + " " + a.getCode(), a.getCurrency(), List.of(PostingService.Line.debit(COMMISSION_EXPENSE, a.getBranchId(), amount),
                    PostingService.Line.credit(LoanBook.AGENT_FLOAT, a.getBranchId(), amount)), ctx.userId())).getId();
            floatEntry(a, AgentFloatEntry.Kind.COMMISSION, amount, "Commission " + month, journal, ctx.userId());
            txns.forEach(t -> t.setCommissionPaidIn(month.toString()));
            transactionRepository.saveAll(txns);
            AgentCommission c = new AgentCommission();
            c.setTenantId(tenantId);
            c.setAgentId(a.getId());
            c.setMonth(month.toString());
            c.setTransactions(txns.size());
            c.setVolume(txns.stream().map(AgentTransaction::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
            c.setAmount(amount);
            c.setJournalEntryId(journal);
            c.setCreatedBy(ctx.userId());
            out.add(commissionRepository.save(c));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<AgentCommission> commissions(UUID agentId, AuthContext ctx) {
        return commissionRepository.findByAgentIdOrderByMonthDesc(find(agentId, ctx).getId());
    }

    @Transactional(readOnly = true)
    public List<AgentTransaction> transactions(UUID agentId, AuthContext ctx) {
        return transactionRepository.findByAgentIdOrderByCreatedAtDesc(find(agentId, ctx).getId());
    }

    /** Agents' e-float against account 2490 at end of day. */
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> floatByCurrency(UUID tenantId) {
        Map<String, BigDecimal> out = new TreeMap<>();
        for (Object[] row : floatRepository.totalsByCurrency(tenantId)) out.put(LoanBook.AGENT_FLOAT + "|" + row[0], (BigDecimal) row[1]);
        return out;
    }

    // ---------------------------------------------------------------- helpers

    private void floatEntry(Agent a, AgentFloatEntry.Kind kind, BigDecimal amount, String reference, UUID journal, UUID actor) {
        AgentFloatEntry e = new AgentFloatEntry();
        e.setTenantId(a.getTenantId());
        e.setAgentId(a.getId());
        e.setCurrency(a.getCurrency());
        e.setKind(kind);
        e.setAmount(amount);
        e.setReference(reference);
        e.setJournalEntryId(journal);
        e.setCreatedBy(actor);
        floatRepository.save(e);
    }

    private Agent active(UUID id, AuthContext ctx) {
        Agent a = find(id, ctx);
        if (a.getStatus() != Agent.Status.ACTIVE) throw new AfriException("The agent is " + a.getStatus() + (a.getStatusReason() == null ? "" : ": " + a.getStatusReason()),
                ResponseEnum.VALIDATION_ERROR);
        return a;
    }

    private Agent find(UUID id, AuthContext ctx) {
        return agentRepository.findByIdAndTenantId(id, tenant(ctx)).orElseThrow(() -> new AfriException("Agent not found", ResponseEnum.NOT_FOUND));
    }

    private static BigDecimal amount(FloatRequest r) {
        if (r == null || r.amount() == null || r.amount().signum() <= 0 || r.channel() == null) throw new AfriException("Give the amount and channel", ResponseEnum.VALIDATION_ERROR);
        return r.amount();
    }

    private static BigDecimal positive(BigDecimal v, BigDecimal current, String what) {
        BigDecimal x = v != null ? v : current;
        if (x == null || x.signum() <= 0) throw new AfriException("Give " + what, ResponseEnum.VALIDATION_ERROR);
        return x;
    }

    private static BigDecimal nonNegative(BigDecimal v, BigDecimal current, BigDecimal fallback) {
        BigDecimal x = v != null ? v : current != null ? current : fallback;
        if (x.signum() < 0) throw new AfriException("Amounts cannot be negative", ResponseEnum.VALIDATION_ERROR);
        return x;
    }

    static UUID tenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
