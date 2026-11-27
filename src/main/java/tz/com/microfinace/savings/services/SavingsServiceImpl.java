package tz.com.microfinace.savings.services;

import tz.com.microfinace.fxReference.services.FxRates;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.compliance.services.TransactionMonitor;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cash.services.TellerCash;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.customer.dto.CustomerProductView;
import tz.com.microfinace.customer.entities.CustomerType;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.kyc.entities.KycTier;
import tz.com.microfinace.kyc.services.KycService;
import tz.com.microfinace.product.dto.VersionResponse;
import tz.com.microfinace.product.entities.*;
import tz.com.microfinace.product.services.ProductCatalog;
import tz.com.microfinace.product.services.ProductEligibility;
import tz.com.microfinace.savings.dto.*;
import tz.com.microfinace.savings.entities.*;
import tz.com.microfinace.savings.repositories.*;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.YearMonth;
import java.util.*;

import static tz.com.microfinace.savings.services.SavingsBook.HUNDRED;
import static tz.com.microfinace.savings.services.SavingsBook.round;

@Service
@Slf4j
@RequiredArgsConstructor
public class SavingsServiceImpl implements SavingsService {
    private static final Set<ProductCategory> TERM = EnumSet.of(ProductCategory.FIXED_DEPOSIT, ProductCategory.LOCKED_SAVINGS);

    private final SavingsAccountRepository accountRepository;
    private final SavingsTransactionRepository transactionRepository;
    private final SavingsHoldRepository holdRepository;
    private final SavingsSettingsRepository settingsRepository;
    private final SavingsBook book;
    private final SavingsInterest interest;
    private final ProductCatalog productCatalog;
    private final CustomerService customerService;
    private final KycService kycService;
    private final OrgUnitDirectory orgUnitDirectory;
    private final PostingService postingService;
    private final ApplicationEventPublisher eventPublisher;
    private final TellerCash tellerCash;
    private final FxRates fxRates;
    private final tz.com.microfinace.accounting.services.FxBalancer fxBalancer;
    private final TransactionMonitor monitor;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.payments.services.MobilePayouts mobilePayouts;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.kyc.services.KycLimits kycLimits;

    // ---------------------------------------------------------------- accounts

    @Override
    @Transactional(readOnly = true)
    public Page<SavingsAccountResponse> searchAccounts(UUID customerId, SavingsAccountStatus status, UUID branchId, Pageable pageable, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        Map<UUID, VersionResponse> versions = new HashMap<>();
        return accountRepository.search(tenantId, customerId, status, branchId, pageable)
                .map(a -> response(a, versions.computeIfAbsent(a.getProductVersionId(), id -> productCatalog.getVersion(tenantId, id)), false));
    }

    @Override
    @Transactional(readOnly = true)
    public SavingsAccountResponse getAccount(UUID accountId, AuthContext ctx) {
        SavingsAccount account = find(accountId, ctx);
        return response(account, version(account), true);
    }

    @Override
    @Transactional
    public SavingsAccountResponse openAccount(OpenAccountRequest request, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        LocalDate today = LocalDate.now();
        CustomerProductView customer = customerService.getForProducts(tenantId, request.getCustomerId());
        if (!customer.isActive()) {
            throw new AfriException(customer.displayName() + " is " + customer.status() + "; accounts are opened for active customers",
                    ResponseEnum.VALIDATION_ERROR);
        }
        UUID branchId = request.getBranchId() != null ? request.getBranchId() : customer.branchId();
        if (branchId == null) {
            throw new AfriException("Choose the branch of the account", ResponseEnum.VALIDATION_ERROR);
        }
        orgUnitDirectory.requireOperatingUnit(tenantId, branchId);
        VersionResponse v = productCatalog.requireSellable(tenantId, request.getProductId(), branchId, today);
        if (v.getFamily() != ProductFamily.SAVINGS) {
            throw new AfriException(v.getProductName() + " is not a savings product", ResponseEnum.VALIDATION_ERROR);
        }
        checkEligibility(customer, v, tenantId, today);
        if (v.getCategory() != ProductCategory.FIXED_DEPOSIT
                && accountRepository.existsByTenantIdAndCustomerIdAndProductIdAndStatusNot(tenantId, customer.id(), v.getProductId(), SavingsAccountStatus.CLOSED)) {
            throw new AfriException(customer.displayName() + " already has an open " + v.getProductName() + " account", ResponseEnum.VALIDATION_ERROR);
        }
        SavingsTerms t = v.getSavingsTerms();
        boolean term = TERM.contains(v.getCategory());
        if (term) {
            if (request.getTermMonths() == null || request.getTermMonths() < t.getMinTermMonths() || request.getTermMonths() > t.getMaxTermMonths()) {
                throw new AfriException("Choose a term of " + t.getMinTermMonths() + " to " + t.getMaxTermMonths() + " months", ResponseEnum.VALIDATION_ERROR);
            }
        } else if (request.getTermMonths() != null || request.getMaturityInstruction() != null) {
            throw new AfriException("Terms and maturity instructions apply to fixed deposits and locked savings only", ResponseEnum.VALIDATION_ERROR);
        }
        boolean joint = customer.type() == CustomerType.JOINT;
        Mandate mandate = request.getMandate() != null ? request.getMandate() : joint ? Mandate.ANY_ONE : Mandate.SINGLE;
        if (joint == (mandate == Mandate.SINGLE)) {
            throw new AfriException(joint ? "A joint account is operated by ANY_ONE or ALL_TO_SIGN" : "Only joint accounts have joint mandates",
                    ResponseEnum.VALIDATION_ERROR);
        }

        SavingsAccount a = new SavingsAccount();
        a.setTenantId(tenantId);
        a.setAccountNo(DocumentNumbers.next("SA", no -> accountRepository.existsByTenantIdAndAccountNo(tenantId, no)));
        a.setCustomerId(customer.id());
        a.setProductId(v.getProductId());
        a.setProductVersionId(v.getId());
        a.setBranchId(branchId);
        a.setCurrency(v.getCurrency());
        a.setMandate(mandate);
        a.setNomineeName(blankToNull(request.getNomineeName()));
        a.setNomineePhone(blankToNull(request.getNomineePhone()));
        a.setNomineeRelationship(blankToNull(request.getNomineeRelationship()));
        a.setOpenedOn(today);
        a.setTermMonths(term ? request.getTermMonths() : null);
        a.setMaturityInstruction(term ? Optional.ofNullable(request.getMaturityInstruction()).orElse(MaturityInstruction.RELEASE) : null);
        boolean needsFunding = term || (t.getMinOpeningBalance() != null && t.getMinOpeningBalance().signum() > 0);
        a.setStatus(needsFunding ? SavingsAccountStatus.PENDING_FUNDING : SavingsAccountStatus.ACTIVE);
        if (!needsFunding) {
            a.setLastAccrualDate(today.minusDays(1));
        }
        a.setCreatedBy(ctx.userId());
        a = accountRepository.save(a);
        log.info("Savings account {} ({}) opened for {} by {}", a.getAccountNo(), v.getProductCode(), customer.customerNo(), ctx.userId());
        publish(SavingsEvent.Type.SAVINGS_ACCOUNT_OPENED, a, null, ctx.userId());
        return response(a, v, true);
    }

    // ---------------------------------------------------------------- deposits and withdrawals

    @Override
    @Transactional
    public TransactionResponse deposit(UUID accountId, TransactionRequest request, String idempotencyKey, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        String key = idempotencyKey(request, idempotencyKey);
        Optional<SavingsTransaction> replay = replay(tenantId, key, accountId);
        if (replay.isPresent()) return withCharges(replay.get());
        SavingsAccount account = find(accountId, ctx);
        VersionResponse v = version(account);
        LocalDate today = LocalDate.now();
        if (!account.isOpen()) {
            throw new AfriException(account.getAccountNo() + " is closed", ResponseEnum.VALIDATION_ERROR);
        }
        if (TERM.contains(v.getCategory()) && account.getStatus() != SavingsAccountStatus.PENDING_FUNDING) {
            throw new AfriException("A term deposit takes a single deposit; open a new one for more money", ResponseEnum.VALIDATION_ERROR);
        }
        checkChannel(request);
        // money in another currency (BP-53 step 3): converted at the published rate less the spread; bank transfers only
        FxRates.Conversion fx = null;
        if (request.getCurrency() != null && !request.getCurrency().equals(account.getCurrency())) {
            if (request.getChannel() != Channel.BANK) {
                throw new AfriException("Only bank transfers can be in another currency; tills hold " + account.getCurrency(), ResponseEnum.VALIDATION_ERROR);
            }
            fx = fxRates.convert(tenantId, today, request.getAmount(), request.getCurrency(), account.getCurrency());
        }
        SavingsSettings settings = settingsRepository.findByTenantId(tenantId).orElse(null);
        if (request.getChannel() == Channel.CASH && settings != null && settings.getLargeCashThreshold() != null
                && request.getAmount().compareTo(settings.getLargeCashThreshold()) >= 0 && isBlank(request.getSourceOfFunds())) {
            throw new AfriException("Cash deposits from " + settings.getLargeCashThreshold().toPlainString() + " need the source of funds",
                    ResponseEnum.VALIDATION_ERROR);
        }
        BigDecimal amount = fx != null ? fx.converted() : request.getAmount();
        if (kycLimits != null && request.getChannel() != Channel.SYSTEM && request.getChannel() != Channel.COMPENSATION) { // KYC tier limits (BP-13 step 2)
            kycLimits.creditRefusal(tenantId, account.getCustomerId(), account.getCurrency(), amount).ifPresent(m -> {
                throw new AfriException(m, ResponseEnum.VALIDATION_ERROR);
            });
        }
        boolean funding = account.getStatus() == SavingsAccountStatus.PENDING_FUNDING;
        SavingsBook.Charge openingFee = account.isOpeningFeeCharged() ? SavingsBook.Charge.NONE
                : book.fee(v, FeeType.ACCOUNT_OPENING, amount, account.getCurrency());
        BigDecimal minimum = v.getSavingsTerms().getMinOpeningBalance();
        if (funding && minimum != null && amount.subtract(openingFee.total()).compareTo(minimum) < 0) {
            throw new AfriException("The first deposit must leave at least " + minimum.toPlainString() + " after the opening fee of "
                    + openingFee.total().toPlainString(), ResponseEnum.VALIDATION_ERROR);
        }
        monitor.check(new TransactionMonitor.Check(tenantId, account.getCustomerId(), "SAVINGS_DEPOSIT:" + (key != null ? key : "AML-" + UUID.randomUUID()),
                "SAVINGS_DEPOSIT", false, request.getChannel().name(), fx != null ? fx.amount() : amount, fx != null ? fx.from() : account.getCurrency(),
                account.getAccountNo(), blankToNull(request.getCounterpartyName()), account.getLastCustomerActivityOn(), null, ctx.userId()));
        ChannelLeg cash = channelLeg(account, request.getChannel(), ctx.userId(), true, amount);
        List<PostingService.Line> journal = new ArrayList<>();
        if (fx == null) {
            journal.add(cash.line(account, amount, true));
        } else {
            // the bank receives the original currency; the spread closes the journal as FX income
            journal.add(new PostingService.Line(cash.accountCode(), account.getBranchId(), fx.amount(), null, account.getProductId(),
                    account.getCustomerId(), "Received " + fx.from() + " " + fx.amount().toPlainString(), fx.from(), null, null));
        }
        journal.add(book.credit(account, book.gl(v, GlRole.SAVINGS_CONTROL), amount));
        journal.addAll(book.feeLines(account, v, openingFee));
        if (fx != null) journal = fxBalancer.balance(tenantId, today, account.getCurrency(), journal, account.getBranchId(), ctx.userId());
        List<SavingsTransaction> written = book.apply(account, event("SAVINGS_DEPOSITED", "Deposit to", request, today, key, ctx),
                List.of(new SavingsBook.Leg(TransactionType.DEPOSIT, Direction.CREDIT, amount, narration(request, "Deposit")),
                        new SavingsBook.Leg(TransactionType.FEE, Direction.DEBIT, openingFee.total(), "Account opening fee")), journal);
        recordCash(account, cash, true, amount, written.get(0), ctx.userId());
        if (fx != null) {
            SavingsTransaction main = written.get(0);
            main.setOriginalAmount(fx.amount());
            main.setOriginalCurrency(fx.from());
            main.setFxRate(fx.rate());
            transactionRepository.save(main);
        }
        if (openingFee.total().signum() > 0 || funding) account.setOpeningFeeCharged(true);
        if (funding) {
            account.setStatus(SavingsAccountStatus.ACTIVE);
            account.setLastAccrualDate(today.minusDays(1));
            if (account.getTermMonths() != null) account.setMaturityDate(today.plusMonths(account.getTermMonths()));
        }
        account.setLastCustomerActivityOn(today);
        accountRepository.save(account);
        publish(SavingsEvent.Type.SAVINGS_DEPOSITED, account, amount, ctx.userId());
        return withCharges(written.get(0));
    }

    @Override
    @Transactional
    public TransactionResponse withdraw(UUID accountId, TransactionRequest request, String idempotencyKey, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        String key = idempotencyKey(request, idempotencyKey);
        Optional<SavingsTransaction> replay = replay(tenantId, key, accountId);
        if (replay.isPresent()) return withCharges(replay.get());
        SavingsAccount account = find(accountId, ctx);
        VersionResponse v = version(account);
        LocalDate today = LocalDate.now();
        if (!systemPayout(request) || request.getChannel() == Channel.SYSTEM) checkChannel(request);
        // paid out in another currency (BP-53 step 3): the amount asked for is what the bank sends; the account pays it at
        // the published rate plus the spread; bank transfers only
        FxRates.Conversion fx = null;
        if (request.getCurrency() != null && !request.getCurrency().equals(account.getCurrency())) {
            if (request.getChannel() != Channel.BANK) {
                throw new AfriException("Only bank transfers can be in another currency; tills hold " + account.getCurrency(), ResponseEnum.VALIDATION_ERROR);
            }
            fx = fxRates.costOf(tenantId, today, request.getAmount(), request.getCurrency(), account.getCurrency());
        }
        BigDecimal amount = fx != null ? fx.converted() : request.getAmount();
        checkWithdrawal(account, v, amount, request.getChannel(), request.getSignedBy(), today, null);
        if (kycLimits != null && request.getChannel() != Channel.SYSTEM) { // KYC tier limits (BP-14)
            kycLimits.debitRefusal(tenantId, account.getCustomerId(), account.getCurrency(), amount).ifPresent(m -> {
                throw new AfriException(m, ResponseEnum.VALIDATION_ERROR);
            });
        }
        if (request.getChannel() == Channel.CASH) {
            channelLeg(account, Channel.CASH, ctx.userId(), false, amount); // the teller's till must be open and hold the cash
        }
        // real-time AML (BP-61): before the money leaves; the customer is not told why (no tipping-off)
        String ref = key != null ? key : "AML-" + UUID.randomUUID();
        TransactionMonitor.Decision aml = monitor.check(new TransactionMonitor.Check(tenantId, account.getCustomerId(), "SAVINGS_WITHDRAWAL:" + ref,
                "SAVINGS_WITHDRAWAL", true, request.getChannel().name(), fx != null ? fx.amount() : amount, fx != null ? fx.from() : account.getCurrency(),
                account.getAccountNo(), blankToNull(request.getCounterpartyName()), account.getLastCustomerActivityOn(), null, ctx.userId()));
        if (aml.blocked()) {
            throw new AfriException("The withdrawal cannot be processed; refer the customer to the branch manager", ResponseEnum.VALIDATION_ERROR);
        }
        SavingsSettings settings = settingsRepository.findByTenantId(tenantId).orElse(null);
        // a card payment was already authorised against a hold (E-44): its clearing is posted, not sent for approval
        boolean aboveInstitutionLimit = request.getChannel() != Channel.CARD && settings != null && settings.getWithdrawalApprovalLimit() != null
                && amount.compareTo(settings.getWithdrawalApprovalLimit()) > 0;
        boolean aboveTellerLimit = request.getChannel() == Channel.CASH && tellerCash.aboveTransactionLimit(tenantId, ctx.userId(), amount, account.getCurrency());
        if (aml.held() || aboveInstitutionLimit || aboveTellerLimit) {
            SavingsTransaction pending = new SavingsTransaction();
            pending.setTenantId(tenantId);
            pending.setAccountId(account.getId());
            pending.setTransactionNo(DocumentNumbers.next("ST", no -> transactionRepository.existsByTenantIdAndTransactionNo(tenantId, no)));
            pending.setType(TransactionType.WITHDRAWAL);
            pending.setDirection(Direction.DEBIT);
            pending.setAmount(amount);
            if (fx != null) { // re-priced at the day's rate when approved; the bank still sends the amount asked for
                pending.setOriginalAmount(fx.amount());
                pending.setOriginalCurrency(fx.from());
                pending.setFxRate(fx.rate());
            }
            pending.setChannel(request.getChannel());
            pending.setBusinessDate(today);
            pending.setExternalRef(request.getExternalRef());
            pending.setIdempotencyKey(ref);
            pending.setStatus(aml.held() ? TransactionStatus.HELD : TransactionStatus.PENDING_APPROVAL);
            pending.setNarration(narration(request, "Withdrawal"));
            pending.setCreatedBy(ctx.userId());
            log.info("Withdrawal of {} from {} {}", amount, account.getAccountNo(), aml.held() ? "held for review" : "waits for approval");
            return TransactionResponse.from(transactionRepository.save(pending));
        }
        if (systemPayout(request)) return TransactionResponse.from(startPayout(account, amount, ref, narration(request, "Withdrawal"), today, ctx.userId(), null));
        return withCharges(postWithdrawal(account, v, amount, request.getChannel(), request.getExternalRef(), key,
                narration(request, "Withdrawal"), today, ctx.userId(), null, fx).get(0));
    }

    /** A mobile-money withdrawal the system pays out itself (no provider reference typed by staff), BP-14 controls. */
    private boolean systemPayout(TransactionRequest request) {
        return request.getChannel() == Channel.MOBILE_MONEY && isBlank(request.getExternalRef()) && mobilePayouts != null && mobilePayouts.enabled()
                && (request.getCurrency() == null || request.getCurrency().isBlank());
    }

    private boolean systemPayout(SavingsTransaction pending) {
        return pending.getChannel() == Channel.MOBILE_MONEY && isBlank(pending.getExternalRef()) && mobilePayouts != null && mobilePayouts.enabled();
    }

    /**
     * BP-14 step 6 by mobile money: the withdrawal waits as PENDING_PAYOUT, its amount reserved, while the money is sent to
     * the customer's own registered phone; it is posted when the provider confirms and released if the payout fails.
     */
    private SavingsTransaction startPayout(SavingsAccount account, BigDecimal amount, String key, String narration, LocalDate today, UUID actorId,
                                           SavingsTransaction existing) {
        SavingsTransaction t = existing;
        if (t == null) {
            t = new SavingsTransaction();
            t.setTenantId(account.getTenantId());
            t.setAccountId(account.getId());
            t.setTransactionNo(DocumentNumbers.next("ST", no -> transactionRepository.existsByTenantIdAndTransactionNo(account.getTenantId(), no)));
            t.setType(TransactionType.WITHDRAWAL);
            t.setDirection(Direction.DEBIT);
            t.setChannel(Channel.MOBILE_MONEY);
            t.setBusinessDate(today);
            t.setIdempotencyKey(key);
            t.setNarration(narration);
            t.setCreatedBy(actorId);
        }
        t.setAmount(amount);
        t.setStatus(TransactionStatus.PENDING_PAYOUT);
        t = transactionRepository.save(t);
        var who = customerService.getForKyc(account.getTenantId(), account.getCustomerId());
        mobilePayouts.request(new tz.com.microfinace.payments.services.MobilePayouts.Request(account.getTenantId(),
                tz.com.microfinace.payments.entities.MobilePayout.Kind.SAVINGS_WITHDRAWAL, t.getId(), t.getTransactionNo(), amount, account.getCurrency(),
                who.phone(), who.displayName(), account.getBranchId(), actorId));
        log.info("Withdrawal {} of {} from {} sent to the customer's wallet", t.getTransactionNo(), amount, account.getAccountNo());
        return t;
    }

    /** The payout's outcome: posted with the provider's reference, or released (refused) when it failed or was cancelled. */
    @org.springframework.context.event.EventListener
    @Transactional
    public void onPayoutSettled(tz.com.microfinace.payments.services.MobilePayoutSettled e) {
        if (e.kind() != tz.com.microfinace.payments.entities.MobilePayout.Kind.SAVINGS_WITHDRAWAL) return;
        SavingsTransaction t = transactionRepository.findById(e.targetId()).filter(x -> x.getStatus() == TransactionStatus.PENDING_PAYOUT).orElse(null);
        if (t == null) return;
        if (!e.paid()) {
            t.setStatus(TransactionStatus.REJECTED);
            t.setReviewComment("Mobile-money payout failed or cancelled; the amount is available again");
            transactionRepository.save(t);
            log.info("Withdrawal {} released: payout {} did not pay", t.getTransactionNo(), e.reference());
            return;
        }
        SavingsAccount account = accountRepository.findById(t.getAccountId()).orElseThrow();
        t.setExternalRef(e.reference());
        postWithdrawal(account, version(account), t.getAmount(), Channel.MOBILE_MONEY, e.reference(), t.getIdempotencyKey(), t.getNarration(), LocalDate.now(),
                t.getCreatedBy(), t, null);
    }


    @Override
    @Transactional(readOnly = true)
    public List<TransactionResponse> getPendingWithdrawals(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return accountRepository.findByTenantIdAndStatusInOrderByAccountNo(tenantId, EnumSet.of(SavingsAccountStatus.ACTIVE)).stream()
                .flatMap(a -> transactionRepository.findByAccountIdAndStatus(a.getId(), TransactionStatus.PENDING_APPROVAL).stream())
                .map(TransactionResponse::from).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public TransactionResponse getTransaction(UUID transactionId, AuthContext ctx) {
        return withCharges(findTransaction(transactionId, ctx));
    }

    @Override
    @Transactional
    public TransactionResponse approveWithdrawal(UUID transactionId, String comment, AuthContext ctx) {
        SavingsTransaction pending = findPending(transactionId, ctx);
        AccessChangeRequest.requireDifferent(pending.getCreatedBy(), ctx.userId());
        SavingsAccount account = find(pending.getAccountId(), ctx);
        VersionResponse v = version(account);
        LocalDate today = LocalDate.now();
        FxRates.Conversion fx = pending.getOriginalCurrency() == null ? null
                : fxRates.costOf(account.getTenantId(), today, pending.getOriginalAmount(), pending.getOriginalCurrency(), account.getCurrency());
        BigDecimal amount = fx != null ? fx.converted() : pending.getAmount();
        checkWithdrawal(account, v, amount, pending.getChannel(), null, today, pending.getId()); // things may have changed while it waited
        if (systemPayout(pending)) {
            pending.setApprovedBy(ctx.userId());
            pending.setApprovedAt(LocalDateTime.now());
            pending.setReviewComment(blankToNull(comment));
            return TransactionResponse.from(startPayout(account, amount, pending.getIdempotencyKey(), pending.getNarration(), today, pending.getCreatedBy(), pending));
        }
        // The pending row itself is posted, so the request and the payment stay one record
        List<SavingsTransaction> written = postWithdrawal(account, v, amount, pending.getChannel(), pending.getExternalRef(),
                pending.getIdempotencyKey(), pending.getNarration(), today, pending.getCreatedBy(), pending, fx);
        SavingsTransaction posted = written.get(0);
        posted.setApprovedBy(ctx.userId());
        posted.setApprovedAt(LocalDateTime.now());
        posted.setReviewComment(blankToNull(comment));
        transactionRepository.save(posted);
        return withCharges(posted);
    }

    /**
     * Compliance decided a held withdrawal (BP-61 step 5): released, it is posted (or waits for the usual approval when
     * above the limit); blocked, it is refused. Called from the AML hold event, inside compliance's transaction.
     */
    @Transactional
    public void settleHeld(UUID tenantId, String reference, boolean released, UUID actorId) {
        if (!reference.startsWith("SAVINGS_WITHDRAWAL:")) return;
        SavingsTransaction held = transactionRepository.findByTenantIdAndIdempotencyKey(tenantId, reference.substring("SAVINGS_WITHDRAWAL:".length()))
                .filter(t -> t.getStatus() == TransactionStatus.HELD).orElse(null);
        if (held == null) return;
        if (!released) {
            held.setStatus(TransactionStatus.REJECTED);
            held.setApprovedBy(actorId);
            held.setApprovedAt(LocalDateTime.now());
            held.setReviewComment("Refused");
            transactionRepository.save(held);
            log.info("Held withdrawal {} refused", held.getTransactionNo());
            return;
        }
        SavingsAccount account = accountRepository.findById(held.getAccountId()).orElseThrow();
        VersionResponse v = version(account);
        LocalDate today = LocalDate.now();
        FxRates.Conversion fx = held.getOriginalCurrency() == null ? null
                : fxRates.costOf(tenantId, today, held.getOriginalAmount(), held.getOriginalCurrency(), account.getCurrency());
        BigDecimal amount = fx != null ? fx.converted() : held.getAmount();
        SavingsSettings settings = settingsRepository.findByTenantId(tenantId).orElse(null);
        boolean aboveInstitutionLimit = settings != null && settings.getWithdrawalApprovalLimit() != null
                && amount.compareTo(settings.getWithdrawalApprovalLimit()) > 0;
        boolean aboveTellerLimit = held.getChannel() == Channel.CASH && tellerCash.aboveTransactionLimit(tenantId, held.getCreatedBy(), amount, account.getCurrency());
        if (aboveInstitutionLimit || aboveTellerLimit) {
            held.setStatus(TransactionStatus.PENDING_APPROVAL); // the branch's own maker-checker still applies
            held.setAmount(amount);
            transactionRepository.save(held);
            return;
        }
        try {
            checkWithdrawal(account, v, amount, held.getChannel(), null, today, held.getId());
            if (systemPayout(held)) {
                startPayout(account, amount, held.getIdempotencyKey(), held.getNarration(), today, held.getCreatedBy(), held);
                return;
            }
            postWithdrawal(account, v, amount, held.getChannel(), held.getExternalRef(), held.getIdempotencyKey(), held.getNarration(), today,
                    held.getCreatedBy(), held, fx);
        } catch (AfriException e) { // things changed while it was held
            held.setStatus(TransactionStatus.REJECTED);
            held.setApprovedBy(actorId);
            held.setApprovedAt(LocalDateTime.now());
            held.setReviewComment("Released after review but no longer possible: " + e.getMessage());
            transactionRepository.save(held);
        }
    }

    @Override
    @Transactional
    public TransactionResponse rejectWithdrawal(UUID transactionId, String comment, AuthContext ctx) {
        SavingsTransaction pending = findPending(transactionId, ctx);
        AccessChangeRequest.requireDifferent(pending.getCreatedBy(), ctx.userId());
        if (isBlank(comment)) {
            throw new AfriException("Say why the withdrawal is rejected", ResponseEnum.VALIDATION_ERROR);
        }
        pending.setStatus(TransactionStatus.REJECTED);
        pending.setApprovedBy(ctx.userId());
        pending.setApprovedAt(LocalDateTime.now());
        pending.setReviewComment(comment.trim());
        return TransactionResponse.from(transactionRepository.save(pending));
    }

    @Override
    @Transactional
    public TransactionResponse reverseTransaction(UUID transactionId, String reason, AuthContext ctx) {
        SavingsTransaction original = findTransaction(transactionId, ctx);
        if (original.getParentId() != null) {
            throw new AfriException("Reverse the main transaction; its fees are reversed with it", ResponseEnum.VALIDATION_ERROR);
        }
        if (original.getStatus() != TransactionStatus.POSTED
                || (original.getType() != TransactionType.DEPOSIT && original.getType() != TransactionType.WITHDRAWAL)) {
            throw new AfriException("Only a posted deposit or withdrawal can be reversed", ResponseEnum.VALIDATION_ERROR);
        }
        if (Objects.equals(original.getCreatedBy(), ctx.userId())) {
            throw new AfriException("A transaction is reversed by someone other than the user who made it", ResponseEnum.FORBIDDEN);
        }
        if (isBlank(reason)) {
            throw new AfriException("Give the reason for the reversal", ResponseEnum.VALIDATION_ERROR);
        }
        SavingsAccount account = find(original.getAccountId(), ctx);
        LocalDate today = LocalDate.now();
        List<SavingsTransaction> group = new ArrayList<>(List.of(original));
        group.addAll(transactionRepository.findByParentId(original.getId()));
        BigDecimal balance = account.getLedgerBalance();
        for (SavingsTransaction t : group) balance = balance.subtract(t.signedAmount());
        if (balance.signum() < 0) {
            throw new AfriException("The account no longer holds enough money to reverse this deposit", ResponseEnum.VALIDATION_ERROR);
        }
        if (original.getChannel() == Channel.CASH) {
            tellerCash.reverse(account.getTenantId(), original.getId().toString(), ctx.userId()); // the till gives back or takes back the cash
        }
        UUID journalId = postingService.reverse(account.getTenantId(), original.getJournalEntryId(), "SAVINGS_REVERSAL:" + original.getId(),
                today, reason.trim(), ctx.userId()).getId();
        SavingsTransaction reversal = null;
        BigDecimal running = account.getLedgerBalance();
        for (SavingsTransaction t : group) {
            running = running.subtract(t.signedAmount());
            SavingsTransaction r = new SavingsTransaction();
            r.setTenantId(t.getTenantId());
            r.setAccountId(t.getAccountId());
            r.setTransactionNo(DocumentNumbers.next("ST", no -> transactionRepository.existsByTenantIdAndTransactionNo(t.getTenantId(), no)));
            r.setType(TransactionType.REVERSAL);
            r.setDirection(t.getDirection() == Direction.CREDIT ? Direction.DEBIT : Direction.CREDIT);
            r.setAmount(t.getAmount());
            r.setChannel(t.getChannel());
            r.setBusinessDate(today);
            r.setStatus(TransactionStatus.POSTED);
            r.setBalanceAfter(running);
            r.setJournalEntryId(journalId);
            r.setReversalOfId(t.getId());
            r.setParentId(reversal == null ? null : reversal.getId());
            r.setNarration("Reversal of " + t.getTransactionNo() + ": " + reason.trim());
            r.setCreatedBy(ctx.userId());
            r = transactionRepository.save(r);
            if (reversal == null) reversal = r;
            t.setStatus(TransactionStatus.REVERSED);
            t.setReversedById(r.getId());
            transactionRepository.save(t);
        }
        account.setLedgerBalance(running);
        accountRepository.save(account);
        log.info("Savings transaction {} reversed by {}: {}", original.getTransactionNo(), ctx.userId(), reason);
        return withCharges(reversal);
    }

    // ---------------------------------------------------------------- holds

    @Override
    @Transactional
    public SavingsAccountResponse placeHold(UUID accountId, HoldRequest request, AuthContext ctx) {
        SavingsAccount account = find(accountId, ctx);
        if (!account.isOpen()) {
            throw new AfriException(account.getAccountNo() + " is closed", ResponseEnum.VALIDATION_ERROR);
        }
        if ((request.getType() == HoldType.FREEZE) != (request.getAmount() == null)) {
            throw new AfriException(request.getType() == HoldType.FREEZE ? "A freeze covers the whole account; leave the amount empty"
                    : "Give the amount to hold", ResponseEnum.VALIDATION_ERROR);
        }
        SavingsHold hold = new SavingsHold();
        hold.setTenantId(account.getTenantId());
        hold.setAccountId(account.getId());
        hold.setType(request.getType());
        hold.setAmount(request.getAmount());
        hold.setReason(request.getReason().trim());
        hold.setReferenceType(blankToNull(request.getReferenceType()));
        hold.setReferenceId(blankToNull(request.getReferenceId()));
        hold.setExpiresOn(request.getExpiresOn());
        hold.setStatus(HoldStatus.ACTIVE);
        hold.setCreatedBy(ctx.userId());
        holdRepository.save(hold);
        log.info("{} placed on {} by {}: {}", request.getType(), account.getAccountNo(), ctx.userId(), request.getReason());
        return response(account, version(account), true);
    }

    @Override
    @Transactional
    public SavingsAccountResponse releaseHold(UUID accountId, UUID holdId, String reason, AuthContext ctx) {
        SavingsAccount account = find(accountId, ctx);
        SavingsHold hold = holdRepository.findByIdAndAccountId(holdId, account.getId())
                .orElseThrow(() -> new AfriException("Hold not found", ResponseEnum.NOT_FOUND));
        if (hold.getStatus() != HoldStatus.ACTIVE) {
            throw new AfriException("The hold is already " + hold.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        // a card authorisation's hold (E-44) is the processor's: cleared or reversed by it, never released by hand
        boolean card = "CARD_AUTH".equals(hold.getReferenceType());
        if (card && ctx.userId() != null) {
            throw new AfriException("A card authorisation's hold is released by its clearing or reversal from the processor", ResponseEnum.FORBIDDEN);
        }
        if (!card && Objects.equals(hold.getCreatedBy(), ctx.userId())) {
            throw new AfriException("A hold is released by someone other than the user who placed it", ResponseEnum.FORBIDDEN);
        }
        hold.setStatus(HoldStatus.RELEASED);
        hold.setReleasedBy(ctx.userId());
        hold.setReleasedAt(LocalDateTime.now());
        hold.setReleaseReason(reason.trim());
        holdRepository.save(hold);
        return response(account, version(account), true);
    }

    // ---------------------------------------------------------------- break and close

    @Override
    @Transactional(readOnly = true)
    public BreakQuote breakQuote(UUID accountId, AuthContext ctx) {
        SavingsAccount account = find(accountId, ctx);
        return quote(account, version(account), LocalDate.now());
    }

    @Override
    @Transactional
    public TransactionResponse breakDeposit(UUID accountId, CloseRequest request, AuthContext ctx) {
        SavingsAccount account = find(accountId, ctx);
        VersionResponse v = version(account);
        LocalDate today = LocalDate.now();
        BreakQuote q = quote(account, v, today);
        requireNoRestrictions(account, today);
        Channel channel = request.getPayoutChannel() == null ? Channel.CASH : request.getPayoutChannel();
        ChannelLeg cash = channelLeg(account, channel, ctx.userId(), false, q.getPayout());
        interest.forfeit(account, v, today, ctx.userId());
        List<PostingService.Line> journal = List.of(
                book.debit(account, book.gl(v, GlRole.SAVINGS_CONTROL), q.getPenalty()),
                book.credit(account, book.gl(v, GlRole.FEE_INCOME), q.getPenalty()),
                book.debit(account, book.gl(v, GlRole.SAVINGS_CONTROL), q.getPayout()),
                cash.line(account, q.getPayout(), false));
        List<SavingsTransaction> written = book.apply(account, new SavingsBook.Event("SAVINGS_WITHDRAWN", "Early break of", channel, today,
                        request.getExternalRef(), "BREAK:" + account.getId(), null, ctx.userId()),
                List.of(new SavingsBook.Leg(TransactionType.WITHDRAWAL, Direction.DEBIT, q.getPayout(), "Early break payout"),
                        new SavingsBook.Leg(TransactionType.EARLY_BREAK_PENALTY, Direction.DEBIT, q.getPenalty(), "Early break penalty")), journal);
        recordCash(account, cash, false, q.getPayout(), written.get(0), ctx.userId());
        closeNow(account, "Early break: " + request.getReason().trim(), today, ctx.userId());
        return withCharges(written.get(0));
    }

    @Override
    @Transactional
    public SavingsAccountResponse closeAccount(UUID accountId, CloseRequest request, AuthContext ctx) {
        SavingsAccount account = find(accountId, ctx);
        VersionResponse v = version(account);
        LocalDate today = LocalDate.now();
        if (!account.isOpen()) {
            throw new AfriException(account.getAccountNo() + " is already closed", ResponseEnum.VALIDATION_ERROR);
        }
        if (account.getStatus() == SavingsAccountStatus.DORMANT) {
            throw new AfriException("Reactivate the dormant account first", ResponseEnum.VALIDATION_ERROR);
        }
        if (account.isLocked(today)) {
            throw new AfriException("The term runs until " + account.getMaturityDate() + "; break the deposit instead", ResponseEnum.VALIDATION_ERROR);
        }
        requireNoRestrictions(account, today);
        if (account.getStatus() == SavingsAccountStatus.ACTIVE) {
            interest.post(account, v, today, ctx.userId());
            SavingsBook.Charge fee = book.fee(v, FeeType.CLOSURE, account.getLedgerBalance(), account.getCurrency());
            if (fee.total().compareTo(account.getLedgerBalance()) > 0) fee = new SavingsBook.Charge(account.getLedgerBalance(), BigDecimal.ZERO);
            BigDecimal payout = account.getLedgerBalance().subtract(fee.total());
            Channel channel = request.getPayoutChannel() == null ? Channel.CASH : request.getPayoutChannel();
            ChannelLeg cash = channelLeg(account, channel, ctx.userId(), false, payout);
            List<PostingService.Line> journal = new ArrayList<>(book.feeLines(account, v, fee));
            journal.add(book.debit(account, book.gl(v, GlRole.SAVINGS_CONTROL), payout));
            journal.add(cash.line(account, payout, false));
            List<SavingsTransaction> written = book.apply(account, new SavingsBook.Event("SAVINGS_WITHDRAWN", "Closure payout of", channel, today, request.getExternalRef(),
                            "CLOSE:" + account.getId(), null, ctx.userId()),
                    List.of(new SavingsBook.Leg(TransactionType.WITHDRAWAL, Direction.DEBIT, payout, "Closure payout"),
                            new SavingsBook.Leg(TransactionType.FEE, Direction.DEBIT, fee.total(), "Closure fee")), journal);
            if (!written.isEmpty()) recordCash(account, cash, false, payout, written.get(0), ctx.userId());
        } else if (account.getLedgerBalance().signum() != 0) {
            throw new AfriException("The account holds money; it cannot be closed before activation", ResponseEnum.VALIDATION_ERROR);
        }
        closeNow(account, request.getReason().trim(), today, ctx.userId());
        return response(account, v, true);
    }

    // ---------------------------------------------------------------- dormancy

    @Override
    @Transactional
    public SavingsAccountResponse requestReactivation(UUID accountId, String reason, AuthContext ctx) {
        SavingsAccount account = find(accountId, ctx);
        if (account.getStatus() != SavingsAccountStatus.DORMANT) {
            throw new AfriException(account.getAccountNo() + " is not dormant", ResponseEnum.VALIDATION_ERROR);
        }
        requireCurrentKyc(account);
        account.setReactivationRequestedBy(ctx.userId());
        account.setReactivationRequestedAt(LocalDateTime.now());
        account.setReactivationReason(reason.trim());
        accountRepository.save(account);
        return response(account, version(account), true);
    }

    @Override
    @Transactional
    public SavingsAccountResponse approveReactivation(UUID accountId, AuthContext ctx) {
        SavingsAccount account = find(accountId, ctx);
        if (account.getStatus() != SavingsAccountStatus.DORMANT || account.getReactivationRequestedBy() == null) {
            throw new AfriException("No reactivation is waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        AccessChangeRequest.requireDifferent(account.getReactivationRequestedBy(), ctx.userId());
        requireCurrentKyc(account);
        account.setStatus(SavingsAccountStatus.ACTIVE);
        account.setDormantSince(null);
        account.setLastCustomerActivityOn(LocalDate.now());
        account.setReactivationRequestedBy(null);
        account.setReactivationRequestedAt(null);
        accountRepository.save(account);
        log.info("Savings account {} reactivated, approved by {}", account.getAccountNo(), ctx.userId());
        return response(account, version(account), true);
    }

    @Override
    @Transactional(readOnly = true)
    public StatementResponse statement(UUID accountId, LocalDate from, LocalDate to, AuthContext ctx) {
        SavingsAccount account = find(accountId, ctx);
        LocalDate end = to == null ? LocalDate.now() : to;
        LocalDate start = from == null ? end.withDayOfMonth(1) : from;
        if (start.isAfter(end)) {
            throw new AfriException("The start date is after the end date", ResponseEnum.VALIDATION_ERROR);
        }
        BigDecimal opening = interest.balanceAtEndOf(account, start.minusDays(1));
        List<TransactionResponse> lines = transactionRepository.statement(account.getId(), start, end).stream().map(TransactionResponse::from).toList();
        return new StatementResponse(account.getAccountNo(), account.getCurrency(), start, end, opening, lines, interest.balanceAtEndOf(account, end));
    }

    // ---------------------------------------------------------------- rules

    private void checkEligibility(CustomerProductView c, VersionResponse v, UUID tenantId, LocalDate today) {
        List<String> reasons = ProductEligibility.unmet(c, v, kycService.approvedTier(tenantId, c.id()), today);
        if (!reasons.isEmpty()) {
            throw new AfriException(v.getProductName() + " is only " + String.join(", ", reasons), ResponseEnum.VALIDATION_ERROR);
        }
    }

    /** Status, holds, term, product limits, mandate and available balance (BP-14 steps 2 to 4). */
    private void checkWithdrawal(SavingsAccount account, VersionResponse v, BigDecimal amount, Channel channel, Set<UUID> signedBy, LocalDate today, UUID pendingId) {
        switch (account.getStatus()) {
            case DORMANT -> throw new AfriException("The account is dormant; reactivate it first", ResponseEnum.VALIDATION_ERROR);
            case PENDING_FUNDING -> throw new AfriException("The account has not been funded yet", ResponseEnum.VALIDATION_ERROR);
            case CLOSED -> throw new AfriException(account.getAccountNo() + " is closed", ResponseEnum.VALIDATION_ERROR);
            default -> { }
        }
        if (book.frozen(account, today)) {
            throw new AfriException("The account is frozen", ResponseEnum.VALIDATION_ERROR);
        }
        SavingsTerms t = v.getSavingsTerms();
        if (account.isLocked(today)) {
            throw new AfriException("The term runs until " + account.getMaturityDate()
                    + (v.getCategory() == ProductCategory.FIXED_DEPOSIT ? "; break the deposit to withdraw early" : ""), ResponseEnum.VALIDATION_ERROR);
        }
        if (Boolean.FALSE.equals(t.getWithdrawalsAllowed()) && account.getMaturityDate() == null) {
            throw new AfriException(v.getProductName() + " does not allow withdrawals", ResponseEnum.VALIDATION_ERROR);
        }
        YearMonth month = YearMonth.from(today);
        if (t.getMaxWithdrawalsPerMonth() != null && pendingId == null
                && transactionRepository.count(account.getId(), TransactionType.WITHDRAWAL, month.atDay(1), month.atEndOfMonth()) >= t.getMaxWithdrawalsPerMonth()) {
            throw new AfriException("The product allows " + t.getMaxWithdrawalsPerMonth() + " withdrawals a month", ResponseEnum.VALIDATION_ERROR);
        }
        if (t.getMaxWithdrawalAmount() != null && pendingId == null
                && transactionRepository.sum(account.getId(), TransactionType.WITHDRAWAL, today, today).add(amount).compareTo(t.getMaxWithdrawalAmount()) > 0) {
            throw new AfriException("Withdrawals are limited to " + t.getMaxWithdrawalAmount().toPlainString() + " a day", ResponseEnum.VALIDATION_ERROR);
        }
        if (account.getMandate() == Mandate.ALL_TO_SIGN && pendingId == null) {
            Set<UUID> required = new HashSet<>(customerService.getForProducts(account.getTenantId(), account.getCustomerId()).jointHolderIds());
            if (signedBy == null || !signedBy.containsAll(required)) {
                throw new AfriException("All joint holders must sign this withdrawal", ResponseEnum.VALIDATION_ERROR);
            }
        }
        BigDecimal fee = book.fee(v, FeeType.WITHDRAWAL, amount, account.getCurrency(), channel).total();
        BigDecimal available = book.available(account, v, today, pendingId);
        if (amount.add(fee).compareTo(available) > 0) {
            throw new AfriException("Not enough available balance: " + round(available, account.getCurrency()).toPlainString() + " available, "
                    + round(amount.add(fee), account.getCurrency()).toPlainString() + " needed including fees", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private List<SavingsTransaction> postWithdrawal(SavingsAccount account, VersionResponse v, BigDecimal amount, Channel channel, String externalRef,
                                                    String key, String narration, LocalDate today, UUID actorId,
                                                    SavingsTransaction approved, FxRates.Conversion fx) {
        SavingsBook.Charge fee = book.fee(v, FeeType.WITHDRAWAL, amount, account.getCurrency(), channel); // not on card payments or remittances unless the product says so
        ChannelLeg cash = channelLeg(account, channel, actorId, false, amount); // an approved withdrawal is paid by the teller who took it
        List<PostingService.Line> journal = new ArrayList<>();
        journal.add(book.debit(account, book.gl(v, GlRole.SAVINGS_CONTROL), amount));
        if (fx == null) {
            journal.add(cash.line(account, amount, false));
        } else {
            // the bank pays out the other currency; the spread closes the journal as FX income
            journal.add(new PostingService.Line(cash.accountCode(), account.getBranchId(), null, fx.amount(), account.getProductId(),
                    account.getCustomerId(), "Paid " + fx.from() + " " + fx.amount().toPlainString(), fx.from(), null, null));
        }
        journal.addAll(book.feeLines(account, v, fee));
        if (fx != null) journal = fxBalancer.balance(account.getTenantId(), today, account.getCurrency(), journal, account.getBranchId(), actorId);
        List<SavingsTransaction> written = book.apply(account, new SavingsBook.Event("SAVINGS_WITHDRAWN", "Withdrawal from", channel, today,
                        externalRef, key, null, actorId),
                List.of(new SavingsBook.Leg(TransactionType.WITHDRAWAL, Direction.DEBIT, amount, narration),
                        new SavingsBook.Leg(TransactionType.FEE, Direction.DEBIT, fee.total(), "Withdrawal fee")), journal, approved);
        recordCash(account, cash, false, amount, written.get(0), actorId);
        if (fx != null) {
            SavingsTransaction main = written.get(0);
            main.setOriginalAmount(fx.amount());
            main.setOriginalCurrency(fx.from());
            main.setFxRate(fx.rate());
            transactionRepository.save(main);
        }
        account.setLastCustomerActivityOn(today);
        accountRepository.save(account);
        publish(SavingsEvent.Type.SAVINGS_WITHDRAWN, account, amount, actorId);
        return written;
    }

    /** The ledger account money moves through; customer cash goes through the teller's till once the institution uses tills. */
    private record ChannelLeg(String accountCode, TellerCash.TillUse till) {
        PostingService.Line line(SavingsAccount account, BigDecimal amount, boolean debit) {
            UUID branch = till != null ? till.branchId() : account.getBranchId(); // cash belongs to the branch whose till holds it
            return new PostingService.Line(accountCode, branch, debit ? amount : null, debit ? null : amount, account.getProductId(),
                    account.getCustomerId(), null);
        }
    }

    private ChannelLeg channelLeg(SavingsAccount account, Channel channel, UUID tellerId, boolean cashIn, BigDecimal amount) {
        if (channel == Channel.CASH) {
            Optional<TellerCash.TillUse> till = tellerCash.prepare(account.getTenantId(), tellerId, cashIn, amount, account.getCurrency());
            if (till.isPresent()) return new ChannelLeg(till.get().accountCode(), till.get());
        }
        return new ChannelLeg(book.channelAccount(account.getTenantId(), channel), null);
    }

    private void recordCash(SavingsAccount account, ChannelLeg leg, boolean cashIn, BigDecimal amount, SavingsTransaction main, UUID actorId) {
        if (leg.till() != null) {
            tellerCash.record(account.getTenantId(), leg.till(), cashIn, amount, main.getId().toString(),
                    (cashIn ? "Deposit " : "Withdrawal ") + main.getTransactionNo() + " " + account.getAccountNo(), actorId);
        }
    }

    private BreakQuote quote(SavingsAccount account, VersionResponse v, LocalDate today) {
        if (v.getCategory() != ProductCategory.FIXED_DEPOSIT || !account.isLocked(today) || account.getStatus() != SavingsAccountStatus.ACTIVE) {
            throw new AfriException("Only an active fixed deposit before maturity can be broken", ResponseEnum.VALIDATION_ERROR);
        }
        BigDecimal rate = Optional.ofNullable(v.getSavingsTerms().getEarlyWithdrawalPenaltyRate()).orElse(BigDecimal.ZERO);
        BigDecimal balance = account.getLedgerBalance();
        BigDecimal penalty = round(balance.multiply(rate, MathContext.DECIMAL64).divide(HUNDRED, MathContext.DECIMAL64), account.getCurrency()).min(balance);
        return new BreakQuote(account.getMaturityDate(), balance, round(account.getAccruedInterest(), account.getCurrency()), penalty, balance.subtract(penalty));
    }

    private void requireNoRestrictions(SavingsAccount account, LocalDate today) {
        if (holdRepository.findByAccountIdAndStatus(account.getId(), HoldStatus.ACTIVE).stream().anyMatch(h -> h.isEffective(today))) {
            throw new AfriException("Release the holds, liens and freezes on the account first", ResponseEnum.VALIDATION_ERROR);
        }
        if (!transactionRepository.findByAccountIdAndStatus(account.getId(), TransactionStatus.PENDING_APPROVAL).isEmpty()) {
            throw new AfriException("A withdrawal is waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private void closeNow(SavingsAccount account, String reason, LocalDate today, UUID actorId) {
        account.setStatus(SavingsAccountStatus.CLOSED);
        account.setClosedOn(today);
        account.setClosedBy(actorId);
        account.setCloseReason(reason);
        accountRepository.save(account);
        publish(SavingsEvent.Type.SAVINGS_ACCOUNT_CLOSED, account, null, actorId);
        log.info("Savings account {} closed by {}: {}", account.getAccountNo(), actorId, reason);
    }

    private void requireCurrentKyc(SavingsAccount account) {
        CustomerProductView customer = customerService.getForProducts(account.getTenantId(), account.getCustomerId());
        if (!customer.isActive() || kycService.approvedTier(account.getTenantId(), account.getCustomerId()).isEmpty()) {
            throw new AfriException("The customer's KYC must be current (refresh it first)", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private static void checkChannel(TransactionRequest request) {
        if (request.getChannel() == Channel.SYSTEM) {
            throw new AfriException("Choose CASH, MOBILE_MONEY or BANK", ResponseEnum.VALIDATION_ERROR);
        }
        if (request.getChannel() != Channel.CASH && isBlank(request.getExternalRef())) {
            throw new AfriException("Give the " + request.getChannel() + " reference", ResponseEnum.VALIDATION_ERROR);
        }
    }

    /** The client's key, else channel + reference; cash without either is not protected against retries. */
    private static String idempotencyKey(TransactionRequest request, String header) {
        if (!isBlank(header)) return header.trim();
        if (!isBlank(request.getExternalRef())) return request.getChannel() + ":" + request.getExternalRef().trim();
        return null;
    }

    private Optional<SavingsTransaction> replay(UUID tenantId, String key, UUID accountId) {
        if (key == null) return Optional.empty();
        Optional<SavingsTransaction> existing = transactionRepository.findByTenantIdAndIdempotencyKey(tenantId, key);
        if (existing.isPresent() && !existing.get().getAccountId().equals(accountId)) {
            throw new AfriException("This idempotency key was used for another account", ResponseEnum.VALIDATION_ERROR);
        }
        return existing;
    }

    private SavingsBook.Event event(String type, String description, TransactionRequest r, LocalDate date, String key, AuthContext ctx) {
        return new SavingsBook.Event(type, description, r.getChannel(), date, blankToNull(r.getExternalRef()), key, blankToNull(r.getSourceOfFunds()), ctx.userId());
    }

    private TransactionResponse withCharges(SavingsTransaction t) {
        TransactionResponse r = TransactionResponse.from(t);
        r.setCharges(transactionRepository.findByParentId(t.getId()).stream().map(TransactionResponse::from).toList());
        return r;
    }

    private SavingsAccountResponse response(SavingsAccount a, VersionResponse v, boolean withHolds) {
        LocalDate today = LocalDate.now();
        return new SavingsAccountResponse(a.getId(), a.getAccountNo(), a.getCustomerId(), a.getProductId(), a.getProductVersionId(), v.getProductName(),
                v.getCategory(), a.getBranchId(), a.getCurrency(), a.getStatus(), a.getLedgerBalance(),
                a.isOpen() ? book.available(a, v, today, null) : BigDecimal.ZERO, book.held(a, today), book.frozen(a, today),
                round(a.getAccruedInterest(), a.getCurrency()), a.getMandate(), a.getNomineeName(), a.getNomineePhone(), a.getNomineeRelationship(),
                a.getOpenedOn(), a.getTermMonths(), a.getMaturityDate(), a.getMaturityInstruction(), a.getLastCustomerActivityOn(), a.getDormantSince(),
                a.getReactivationRequestedBy() != null, a.getClosedOn(), a.getCloseReason(),
                withHolds ? holdRepository.findByAccountIdOrderByCreatedAtDesc(a.getId()).stream().map(HoldResponse::from).toList() : null);
    }

    private void publish(SavingsEvent.Type type, SavingsAccount a, BigDecimal amount, UUID actorId) {
        eventPublisher.publishEvent(new SavingsEvent(type, a.getTenantId(), a.getId(), a.getAccountNo(), a.getCustomerId(), amount, actorId));
    }

    private VersionResponse version(SavingsAccount account) {
        return productCatalog.getVersion(account.getTenantId(), account.getProductVersionId());
    }

    private SavingsAccount find(UUID accountId, AuthContext ctx) {
        // Another institution's account is "not found", so its existence is not revealed
        return accountRepository.findByIdAndTenantId(accountId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Savings account not found", ResponseEnum.NOT_FOUND));
    }

    private SavingsTransaction findTransaction(UUID transactionId, AuthContext ctx) {
        return transactionRepository.findByIdAndTenantId(transactionId, requireTenant(ctx))
                .orElseThrow(() -> new AfriException("Transaction not found", ResponseEnum.NOT_FOUND));
    }

    private SavingsTransaction findPending(UUID transactionId, AuthContext ctx) {
        SavingsTransaction t = findTransaction(transactionId, ctx);
        if (t.getStatus() != TransactionStatus.PENDING_APPROVAL) {
            throw new AfriException(t.getTransactionNo() + " is " + t.getStatus() + ", not waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        return t;
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) {
            throw new AfriException("Savings accounts belong to an institution; sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        }
        return ctx.tenantId();
    }

    private static String narration(TransactionRequest r, String fallback) {
        return isBlank(r.getNarration()) ? fallback : r.getNarration().trim();
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String blankToNull(String s) {
        return isBlank(s) ? null : s.trim();
    }
}
