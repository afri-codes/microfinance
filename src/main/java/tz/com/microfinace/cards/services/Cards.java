package tz.com.microfinace.cards.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cards.entities.Card;
import tz.com.microfinace.cards.entities.CardAuthorisation;
import tz.com.microfinace.cards.entities.CardProgram;
import tz.com.microfinace.cards.entities.CardSettlement;
import tz.com.microfinace.cards.repositories.CardAuthorisationRepository;
import tz.com.microfinace.cards.repositories.CardProgramRepository;
import tz.com.microfinace.cards.repositories.CardRepository;
import tz.com.microfinace.cards.repositories.CardSettlementRepository;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.compliance.services.TransactionMonitor;
import tz.com.microfinace.eod.services.SubledgerSource;
import tz.com.microfinace.fxReference.services.FxRates;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.openBanking.entities.ApiClient;
import tz.com.microfinace.savings.dto.HoldRequest;
import tz.com.microfinace.savings.dto.HoldResponse;
import tz.com.microfinace.savings.dto.SavingsAccountResponse;
import tz.com.microfinace.savings.dto.TransactionRequest;
import tz.com.microfinace.savings.entities.HoldType;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;

/**
 * Debit cards through a card processor (E-44). The processor issues the card and keeps its number; the institution
 * keeps the processor's token, the last four digits and the expiry (PCI DSS: no card numbers here; anything that looks
 * like one is refused). The processor asks for each authorisation in real time: the card, the channel, the country,
 * the limits, AML and the account's available balance decide, and an approved amount is held on the account. Clearing
 * releases the hold and debits the account against the card scheme settlement (2494), which is paid to the processor
 * by two people; a reversal releases the hold.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class Cards implements SubledgerSource {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final CardProgramRepository programRepository;
    private final CardRepository cardRepository;
    private final CardAuthorisationRepository authRepository;
    private final CardSettlementRepository settlementRepository;
    private final SavingsService savingsService;
    private final SavingsDirectory savingsDirectory;
    private final TransactionMonitor monitor;
    private final FxRates fxRates;
    private final PostingService postingService;
    private final GlAccountDirectory glAccounts;
    private final LoanBook loanBook;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CardOperations operations;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.cards.repositories.CardRefundRepository refundRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private tz.com.microfinace.cards.repositories.CardDisputeRepository disputeRepository;
    @PersistenceContext
    private EntityManager entityManager;

    public record ProgramRequest(String productName, String processorName, String processorClientId, String processorUrl, BigDecimal perTransactionLimit,
                                 BigDecimal dailyLimit, BigDecimal atmDailyLimit, String homeCountry, UUID branchId, Boolean enabled) {
    }

    public record Controls(Boolean posEnabled, Boolean ecomEnabled, Boolean atmEnabled, Boolean abroadEnabled, BigDecimal dailyLimit, BigDecimal atmDailyLimit) {
    }

    public record AuthRequest(String cardToken, String authId, BigDecimal amount, String currency, String merchant, String mcc, CardAuthorisation.CardChannel channel,
                              String country) {
    }

    public record AuthResponse(String authId, String decision, String reason, String authCode) {
    }

    public record ClearingRequest(String cardToken, String authId, BigDecimal amount) {
    }

    // ---------------------------------------------------------------- programme and cards (staff)

    @Transactional
    public CardProgram program(ProgramRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || blank(r.productName()) || blank(r.processorName()) || blank(r.processorClientId()) || blank(r.processorUrl()) || r.perTransactionLimit() == null
                || r.dailyLimit() == null || r.atmDailyLimit() == null || r.branchId() == null) {
            throw new AfriException("Give the card product, the processor, its partner client and issuing URL, the limits and the branch", ResponseEnum.VALIDATION_ERROR);
        }
        CardProgram p = programRepository.findByTenantId(tenantId).orElseGet(CardProgram::new);
        p.setTenantId(tenantId);
        p.setProductName(r.productName().trim());
        p.setProcessorName(r.processorName().trim());
        p.setProcessorClientId(r.processorClientId().trim());
        p.setProcessorUrl(r.processorUrl().trim().replaceAll("/+$", ""));
        p.setPerTransactionLimit(r.perTransactionLimit());
        p.setDailyLimit(r.dailyLimit());
        p.setAtmDailyLimit(r.atmDailyLimit());
        if (!blank(r.homeCountry())) p.setHomeCountry(r.homeCountry().trim().toUpperCase(Locale.ROOT));
        p.setBranchId(r.branchId());
        p.setEnabled(r.enabled() == null || r.enabled());
        p.setUpdatedBy(ctx.userId());
        glAccounts.ensureDefaultAccount(tenantId, LoanBook.CARD_SETTLEMENT, ctx.userId());
        return programRepository.save(p);
    }

    public record FeesRequest(BigDecimal issuanceFee, BigDecimal annualFee, BigDecimal atmWithdrawalFee, BigDecimal foreignFeePercent, Integer disputeWindowDays) {
    }

    /** The programme's fees and dispute window; empty fees are none. */
    @Transactional
    public CardProgram fees(FeesRequest r, AuthContext ctx) {
        CardProgram p = programRepository.findByTenantId(requireTenant(ctx)).orElseThrow(() -> new AfriException("The card programme is not set up", ResponseEnum.VALIDATION_ERROR));
        if (r == null) throw new AfriException("Give the fees", ResponseEnum.VALIDATION_ERROR);
        for (BigDecimal x : new BigDecimal[]{r.issuanceFee(), r.annualFee(), r.atmWithdrawalFee(), r.foreignFeePercent()}) {
            if (x != null && x.signum() < 0) throw new AfriException("Fees are not negative", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.foreignFeePercent() != null && r.foreignFeePercent().compareTo(BigDecimal.TEN) > 0) throw new AfriException("The foreign transaction fee is at most 10%", ResponseEnum.VALIDATION_ERROR);
        if (r.disputeWindowDays() != null && (r.disputeWindowDays() < 30 || r.disputeWindowDays() > 540)) throw new AfriException("The dispute window is 30 to 540 days", ResponseEnum.VALIDATION_ERROR);
        p.setIssuanceFee(r.issuanceFee());
        p.setAnnualFee(r.annualFee());
        p.setAtmWithdrawalFee(r.atmWithdrawalFee());
        p.setForeignFeePercent(r.foreignFeePercent());
        p.setDisputeWindowDays(r.disputeWindowDays());
        p.setUpdatedBy(ctx.userId());
        return programRepository.save(p);
    }

    @Transactional(readOnly = true)
    public Optional<CardProgram> programOf(AuthContext ctx) {
        return programRepository.findByTenantId(requireTenant(ctx));
    }

    /** Ordered from the processor for the account holder: the processor answers with its token, last four digits and expiry only. */
    @Transactional
    public Card issue(UUID accountId, String nameOnCard, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        CardProgram p = programRepository.findByTenantId(tenantId).filter(CardProgram::isEnabled)
                .orElseThrow(() -> new AfriException("The card programme is not set up", ResponseEnum.VALIDATION_ERROR));
        if (accountId == null || blank(nameOnCard) || nameOnCard.trim().length() > 26) throw new AfriException("Give the account and the name on the card (at most 26 letters)", ResponseEnum.VALIDATION_ERROR);
        SavingsAccountResponse account = savingsService.getAccount(accountId, ctx);
        if (!"ACTIVE".equals(String.valueOf(account.getStatus()))) throw new AfriException("The account is " + account.getStatus(), ResponseEnum.VALIDATION_ERROR);
        String cardNo = DocumentNumbers.next("CRD", no -> cardRepository.existsByTenantIdAndCardNo(tenantId, no));
        Map<String, Object> issued = processorIssue(p, Map.of("reference", cardNo, "nameOnCard", nameOnCard.trim().toUpperCase(Locale.ROOT),
                "customerRef", account.getCustomerId().toString()));
        String token = Objects.toString(issued.get("cardToken"), null), last4 = Objects.toString(issued.get("last4"), null);
        if (blank(token) || last4 == null || !last4.matches("\\d{4}") || !(issued.get("expiryMonth") instanceof Number m) || !(issued.get("expiryYear") instanceof Number y)) {
            throw new AfriException("The processor's answer lacks the token, last four digits or expiry", ResponseEnum.VALIDATION_ERROR);
        }
        Card c = new Card();
        c.setTenantId(tenantId);
        c.setCardNo(cardNo);
        c.setCustomerId(account.getCustomerId());
        c.setAccountId(accountId);
        c.setProcessorToken(token);
        c.setLast4(last4);
        c.setExpiryMonth(m.intValue());
        c.setExpiryYear(y.intValue());
        c.setNameOnCard(nameOnCard.trim().toUpperCase(Locale.ROOT));
        c.setDailyLimit(p.getDailyLimit());
        c.setAtmDailyLimit(p.getAtmDailyLimit());
        c.setIssuedBy(ctx.userId());
        c.setCreatedBy(ctx.userId());
        log.info("Card {} issued on {} ending {}", cardNo, account.getAccountNo(), last4);
        c = cardRepository.save(c);
        if (operations != null) operations.charge(c, tz.com.microfinace.cards.entities.CardFee.Type.ISSUANCE, p.getIssuanceFee(), "ISSUANCE:" + c.getId());
        return c;
    }

    /** Staff: lost or stolen (for good), blocked or reinstated, or closed. */
    @Transactional
    public Card setStatus(UUID id, Card.Status to, String reason, AuthContext ctx) {
        Card c = cardRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Card not found", ResponseEnum.NOT_FOUND));
        if (c.getStatus() == Card.Status.LOST || c.getStatus() == Card.Status.CLOSED) throw new AfriException("The card is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (to != Card.Status.ACTIVE && blank(reason)) throw new AfriException("Give the reason", ResponseEnum.VALIDATION_ERROR);
        c.setStatus(to);
        c.setBlockedByCustomer(false);
        c.setStatusReason(blank(reason) ? null : reason.trim());
        c.setUpdatedBy(ctx.userId());
        return cardRepository.save(c);
    }

    @Transactional(readOnly = true)
    public List<Card> cards(UUID customerId, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return customerId == null ? cardRepository.findTop200ByTenantIdOrderByCreatedAtDesc(tenantId) : cardRepository.findByTenantIdAndCustomerIdOrderByCreatedAtDesc(tenantId, customerId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> card(UUID id, AuthContext ctx) {
        Card c = cardRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Card not found", ResponseEnum.NOT_FOUND));
        return Map.of("card", c, "authorisations", authRepository.findTop50ByCardIdOrderByCreatedAtDesc(c.getId()));
    }

    // ---------------------------------------------------------------- the customer (app)

    @Transactional(readOnly = true)
    public List<Map<String, Object>> myCards(UUID tenantId, UUID customerId) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Card c : cardRepository.findByTenantIdAndCustomerIdOrderByCreatedAtDesc(tenantId, customerId)) {
            out.add(Map.of("card", c, "recent", authRepository.findTop50ByCardIdOrderByCreatedAtDesc(c.getId()).stream().limit(10).toList()));
        }
        return out;
    }

    /** The customer blocks their card at once, or unblocks one they blocked themselves (not one staff blocked or reported lost). */
    @Transactional
    public Card customerBlock(UUID tenantId, UUID customerId, UUID cardId, boolean block) {
        Card c = mine(tenantId, customerId, cardId);
        if (block) {
            if (c.getStatus() != Card.Status.ACTIVE) throw new AfriException("The card is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
            c.setStatus(Card.Status.BLOCKED);
            c.setBlockedByCustomer(true);
            c.setStatusReason("Blocked by the customer in the app");
        } else {
            if (c.getStatus() != Card.Status.BLOCKED || !c.isBlockedByCustomer()) {
                throw new AfriException(c.getStatus() == Card.Status.BLOCKED ? "The institution blocked this card: call the branch" : "The card is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
            }
            c.setStatus(Card.Status.ACTIVE);
            c.setBlockedByCustomer(false);
            c.setStatusReason(null);
        }
        return cardRepository.save(c);
    }

    /** Channels on or off; limits only at or below the programme's. */
    @Transactional
    public Card controls(UUID tenantId, UUID customerId, UUID cardId, Controls r) {
        Card c = mine(tenantId, customerId, cardId);
        CardProgram p = programRepository.findByTenantId(tenantId).orElseThrow();
        if (r.posEnabled() != null) c.setPosEnabled(r.posEnabled());
        if (r.ecomEnabled() != null) c.setEcomEnabled(r.ecomEnabled());
        if (r.atmEnabled() != null) c.setAtmEnabled(r.atmEnabled());
        if (r.abroadEnabled() != null) c.setAbroadEnabled(r.abroadEnabled());
        if (r.dailyLimit() != null) {
            if (r.dailyLimit().signum() < 0 || r.dailyLimit().compareTo(p.getDailyLimit()) > 0) throw new AfriException("The daily limit is 0 to " + p.getDailyLimit().toPlainString(), ResponseEnum.VALIDATION_ERROR);
            c.setDailyLimit(r.dailyLimit());
        }
        if (r.atmDailyLimit() != null) {
            if (r.atmDailyLimit().signum() < 0 || r.atmDailyLimit().compareTo(p.getAtmDailyLimit()) > 0) {
                throw new AfriException("The cash withdrawal limit is 0 to " + p.getAtmDailyLimit().toPlainString(), ResponseEnum.VALIDATION_ERROR);
            }
            c.setAtmDailyLimit(r.atmDailyLimit());
        }
        return cardRepository.save(c);
    }

    // ---------------------------------------------------------------- the processor (partner API)

    @Transactional(readOnly = true)
    public CardProgram programOfProcessor(UUID tenantId, ApiClient client) {
        return programRepository.findByTenantId(tenantId).filter(p -> p.isEnabled() && p.getProcessorClientId().equals(client.getClientId()))
                .orElseThrow(() -> new AfriException("You are not this institution's card processor", ResponseEnum.FORBIDDEN));
    }

    /** Real-time authorisation: approved (the amount held on the account) or declined with the reason; idempotent by authId. */
    @Transactional
    public AuthResponse authorise(CardProgram p, AuthRequest r) {
        if (r == null || blank(r.cardToken()) || blank(r.authId()) || r.amount() == null || r.amount().signum() <= 0 || blank(r.currency()) || r.channel() == null) {
            throw new AfriException("Give the card token, your authorisation id, a positive amount, the currency and the channel", ResponseEnum.VALIDATION_ERROR);
        }
        Card c = cardRepository.findByTenantIdAndProcessorToken(p.getTenantId(), r.cardToken()).orElse(null);
        if (c == null) return new AuthResponse(r.authId(), "DECLINED", "UNKNOWN_CARD", null);
        Optional<CardAuthorisation> seen = authRepository.findByCardIdAndAuthId(c.getId(), r.authId());
        if (seen.isPresent()) return answer(seen.get());
        CardAuthorisation a = new CardAuthorisation();
        a.setTenantId(p.getTenantId());
        a.setCardId(c.getId());
        a.setAuthId(r.authId());
        a.setAmount(r.amount());
        a.setCurrency(r.currency().trim().toUpperCase(Locale.ROOT));
        a.setMerchant(blank(r.merchant()) ? null : r.merchant().trim().substring(0, Math.min(120, r.merchant().trim().length())));
        a.setMcc(blank(r.mcc()) ? null : r.mcc().trim());
        a.setChannel(r.channel());
        a.setCountry(blank(r.country()) ? p.getHomeCountry() : r.country().trim().toUpperCase(Locale.ROOT));
        String accountCurrency = savingsDirectory.balance(p.getTenantId(), c.getAccountId()).map(SavingsDirectory.AccountBalance::currency).orElseThrow();
        BigDecimal billed = a.getCurrency().equals(accountCurrency) ? r.amount()
                : fxRates.costOf(p.getTenantId(), LocalDate.now(), r.amount(), a.getCurrency(), accountCurrency).converted();
        a.setBilledAmount(billed);
        String refusal = refusal(p, c, a);
        if (refusal == null) {
            TransactionMonitor.Decision aml = monitor.check(new TransactionMonitor.Check(p.getTenantId(), c.getCustomerId(), "CARD_AUTH:" + c.getId() + ":" + r.authId(),
                    "CARD_PAYMENT", true, "CARD", billed, accountCurrency, c.getCardNo(), a.getMerchant(), null, null, null));
            if (aml.blocked() || aml.held()) refusal = "DO_NOT_HONOUR"; // no tipping-off
        }
        if (refusal == null) {
            AuthContext system = new AuthContext(null, p.getTenantId(), null, "SYSTEM");
            SavingsAccountResponse account = savingsService.getAccount(c.getAccountId(), system);
            if (account.getAvailableBalance() == null || account.getAvailableBalance().compareTo(billed) < 0) {
                refusal = "INSUFFICIENT_FUNDS";
            } else {
                SavingsAccountResponse held = savingsService.placeHold(c.getAccountId(), new HoldRequest(HoldType.HOLD, billed, "Card authorisation "
                        + (a.getMerchant() == null ? "" : a.getMerchant()), "CARD_AUTH", r.authId(), LocalDate.now().plusDays(10)), system);
                a.setHoldId(held.getHolds().stream().filter(h -> "CARD_AUTH".equals(h.getReferenceType()) && r.authId().equals(h.getReferenceId()))
                        .map(HoldResponse::getId).findFirst().orElse(null));
            }
        }
        a.setStatus(refusal == null ? CardAuthorisation.Status.APPROVED : CardAuthorisation.Status.DECLINED);
        a.setDeclineReason(refusal);
        if (refusal == null) a.setAuthCode(String.format("%06d", RANDOM.nextInt(1_000_000)));
        a = authRepository.save(a);
        log.info("CARD_AUTH {} card {} {} {} {}: {}", r.authId(), c.getCardNo(), a.getAmount(), a.getCurrency(), a.getChannel(), refusal == null ? "APPROVED" : refusal);
        return answer(a);
    }

    /** The final amount (at most the authorised one): the hold is released and the account debited; idempotent. */
    @Transactional
    public CardAuthorisation clear(CardProgram p, ClearingRequest r) {
        CardAuthorisation a = authorisation(p, r == null ? null : r.cardToken(), r == null ? null : r.authId());
        if (a.getStatus() == CardAuthorisation.Status.CLEARED) return a;
        if (a.getStatus() != CardAuthorisation.Status.APPROVED) throw new AfriException("The authorisation is " + a.getStatus(), ResponseEnum.VALIDATION_ERROR);
        BigDecimal amount = r.amount() == null ? a.getAmount() : r.amount();
        if (amount.signum() <= 0 || amount.compareTo(a.getAmount()) > 0) throw new AfriException("Clear at most the authorised " + a.getAmount().toPlainString(), ResponseEnum.VALIDATION_ERROR);
        BigDecimal billed = amount.compareTo(a.getAmount()) == 0 ? a.getBilledAmount()
                : a.getBilledAmount().multiply(amount).divide(a.getAmount(), 2, RoundingMode.HALF_UP);
        Card c = cardRepository.findById(a.getCardId()).orElseThrow();
        AuthContext system = new AuthContext(null, p.getTenantId(), null, "SYSTEM");
        if (a.getHoldId() != null) savingsService.releaseHold(c.getAccountId(), a.getHoldId(), "Card payment cleared", system);
        var t = savingsService.withdraw(c.getAccountId(), new TransactionRequest(billed, tz.com.microfinace.savings.entities.Channel.CARD, a.getAuthId(),
                "Card " + c.getLast4() + " " + (a.getMerchant() == null ? a.getChannel().name() : a.getMerchant()), null, null, null, a.getMerchant()), "CARD_CLEAR:" + a.getId(), system);
        a.setClearedAmount(billed);
        a.setTransactionId(t.getId());
        a.setStatus(CardAuthorisation.Status.CLEARED);
        a.setClearedAt(LocalDateTime.now());
        if (!"POSTED".equals(String.valueOf(t.getStatus()))) log.warn("CARD_CLEARING {} is {} on the account: compliance review", a.getAuthId(), t.getStatus());
        a = authRepository.save(a);
        if (operations != null) operations.afterClearing(p, c, a); // ATM and foreign transaction fees
        return a;
    }

    /** The payment did not complete: the hold is released; idempotent. */
    @Transactional
    public CardAuthorisation reverse(CardProgram p, ClearingRequest r) {
        CardAuthorisation a = authorisation(p, r == null ? null : r.cardToken(), r == null ? null : r.authId());
        if (a.getStatus() == CardAuthorisation.Status.REVERSED) return a;
        if (a.getStatus() != CardAuthorisation.Status.APPROVED) throw new AfriException("The authorisation is " + a.getStatus(), ResponseEnum.VALIDATION_ERROR);
        Card c = cardRepository.findById(a.getCardId()).orElseThrow();
        if (a.getHoldId() != null) savingsService.releaseHold(c.getAccountId(), a.getHoldId(), "Card authorisation reversed", new AuthContext(null, p.getTenantId(), null, "SYSTEM"));
        a.setStatus(CardAuthorisation.Status.REVERSED);
        return authRepository.save(a);
    }

    // ---------------------------------------------------------------- settlement with the processor (staff)

    @Transactional
    public CardSettlement prepareSettlement(AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (!settlementRepository.findByTenantIdAndStatus(tenantId, CardSettlement.Status.PREPARED).isEmpty()) {
            throw new AfriException("A card settlement is waiting to be paid", ResponseEnum.VALIDATION_ERROR);
        }
        List<CardAuthorisation> cleared = authRepository.findByTenantIdAndStatusAndSettlementIdIsNull(tenantId, CardAuthorisation.Status.CLEARED);
        if (cleared.isEmpty()) throw new AfriException("No cleared card payments to settle", ResponseEnum.VALIDATION_ERROR);
        // the processor's refunds and lost chargebacks reduce what we pay it
        List<tz.com.microfinace.cards.entities.CardRefund> refunds = refundRepository == null ? List.of() : refundRepository.findByTenantIdAndSettlementIdIsNull(tenantId);
        List<tz.com.microfinace.cards.entities.CardDispute> won = disputeRepository == null ? List.of()
                : disputeRepository.findByTenantIdAndStatusAndSettlementIdIsNull(tenantId, tz.com.microfinace.cards.entities.CardDispute.Status.WON);
        BigDecimal credits = refunds.stream().map(tz.com.microfinace.cards.entities.CardRefund::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add)
                .add(won.stream().map(tz.com.microfinace.cards.entities.CardDispute::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal gross = cleared.stream().map(CardAuthorisation::getClearedAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (gross.compareTo(credits) <= 0) {
            throw new AfriException("Refunds and chargebacks (" + credits.toPlainString() + ") cover the payments (" + gross.toPlainString() + "): wait for more payments", ResponseEnum.VALIDATION_ERROR);
        }
        String currency = savingsDirectory.balance(tenantId, cardRepository.findById(cleared.get(0).getCardId()).orElseThrow().getAccountId())
                .map(SavingsDirectory.AccountBalance::currency).orElseThrow();
        CardSettlement s = new CardSettlement();
        s.setTenantId(tenantId);
        s.setSettlementNo(DocumentNumbers.next("CST", no -> settlementRepository.existsByTenantIdAndSettlementNo(tenantId, no)));
        s.setPayments(cleared.size());
        s.setAmount(gross.subtract(credits));
        s.setCurrency(currency);
        s.setPreparedBy(ctx.userId());
        s.setCreatedBy(ctx.userId());
        s = settlementRepository.save(s);
        for (CardAuthorisation a : cleared) a.setSettlementId(s.getId());
        authRepository.saveAll(cleared);
        for (var f : refunds) {
            f.setSettlementId(s.getId());
            refundRepository.save(f);
        }
        for (var d : won) {
            d.setSettlementId(s.getId());
            disputeRepository.save(d);
        }
        return s;
    }

    @Transactional
    public CardSettlement paySettlement(UUID id, String bankReference, AuthContext ctx) {
        CardSettlement s = settlementRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Settlement not found", ResponseEnum.NOT_FOUND));
        if (s.getStatus() != CardSettlement.Status.PREPARED) throw new AfriException("The settlement is " + s.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(s.getPreparedBy(), ctx.userId());
        if (blank(bankReference)) throw new AfriException("Give the transfer reference of the payment to the processor", ResponseEnum.VALIDATION_ERROR);
        CardProgram p = programRepository.findByTenantId(s.getTenantId()).orElseThrow();
        String bank = loanBook.channel(s.getTenantId(), p.getBranchId(), tz.com.microfinace.loans.entities.Channel.BANK, ctx.userId(), false, s.getAmount(), s.getCurrency()).accountCode();
        s.setJournalEntryId(postingService.post(new PostingService.Posting(s.getTenantId(), "CARD_SETTLED:" + s.getId(), "CARD_SCHEME_SETTLED", LocalDate.now(),
                "Card settlement " + s.getSettlementNo() + " to " + p.getProcessorName() + " (" + bankReference.trim() + ")", s.getCurrency(),
                List.of(PostingService.Line.debit(LoanBook.CARD_SETTLEMENT, p.getBranchId(), s.getAmount()), PostingService.Line.credit(bank, p.getBranchId(), s.getAmount())),
                ctx.userId())).getId());
        s.setStatus(CardSettlement.Status.PAID);
        s.setPaidBy(ctx.userId());
        s.setPaidAt(LocalDateTime.now());
        s.setBankReference(bankReference.trim());
        return settlementRepository.save(s);
    }

    @Transactional(readOnly = true)
    public List<CardSettlement> settlements(AuthContext ctx) {
        return settlementRepository.findByTenantIdOrderByCreatedAtDesc(requireTenant(ctx));
    }

    // ---------------------------------------------------------------- reconciliation: owed to the processor

    @Override
    public String name() {
        return "Card scheme settlement";
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId) {
        Map<String, BigDecimal> out = new TreeMap<>();
        List<CardAuthorisation> owed = new ArrayList<>(authRepository.findByTenantIdAndStatusAndSettlementIdIsNull(tenantId, CardAuthorisation.Status.CLEARED));
        for (CardSettlement s : settlementRepository.findByTenantIdAndStatus(tenantId, CardSettlement.Status.PREPARED)) owed.addAll(authRepository.findBySettlementId(s.getId()));
        for (CardAuthorisation a : owed) {
            String currency = cardRepository.findById(a.getCardId()).flatMap(c -> savingsDirectory.balance(tenantId, c.getAccountId())).map(SavingsDirectory.AccountBalance::currency).orElse("");
            out.merge(LoanBook.CARD_SETTLEMENT + "|" + currency, a.getClearedAmount(), BigDecimal::add);
        }
        // refunds and won chargebacks not yet netted in a paid settlement reduce what is owed
        Set<UUID> prepared = new HashSet<>();
        for (CardSettlement s : settlementRepository.findByTenantIdAndStatus(tenantId, CardSettlement.Status.PREPARED)) prepared.add(s.getId());
        if (refundRepository != null) {
            List<tz.com.microfinace.cards.entities.CardRefund> open = new ArrayList<>(refundRepository.findByTenantIdAndSettlementIdIsNull(tenantId));
            for (UUID s : prepared) open.addAll(refundRepository.findBySettlementId(s));
            for (var f : open) out.merge(LoanBook.CARD_SETTLEMENT + "|" + f.getCurrency(), f.getAmount().negate(), BigDecimal::add);
        }
        if (disputeRepository != null) {
            List<tz.com.microfinace.cards.entities.CardDispute> open = new ArrayList<>(disputeRepository.findByTenantIdAndStatusAndSettlementIdIsNull(tenantId,
                    tz.com.microfinace.cards.entities.CardDispute.Status.WON));
            for (UUID s : prepared) open.addAll(disputeRepository.findBySettlementId(s));
            for (var d : open) out.merge(LoanBook.CARD_SETTLEMENT + "|" + d.getCurrency(), d.getAmount().negate(), BigDecimal::add);
        }
        return out;
    }

    @Override
    public boolean debitNormal() {
        return false;
    }

    // ---------------------------------------------------------------- helpers

    /** Why an authorisation is refused, by the card's own rules (null when it may go on). */
    String refusal(CardProgram p, Card c, CardAuthorisation a) {
        if (c.getStatus() != Card.Status.ACTIVE) return c.getStatus() == Card.Status.LOST ? "LOST_CARD" : "CARD_BLOCKED";
        if (YearMonth.of(c.getExpiryYear(), c.getExpiryMonth()).isBefore(YearMonth.now())) return "EXPIRED_CARD";
        boolean enabled = switch (a.getChannel()) {
            case POS, CONTACTLESS -> c.isPosEnabled();
            case ECOM -> c.isEcomEnabled();
            case ATM -> c.isAtmEnabled();
        };
        if (!enabled) return "CHANNEL_OFF";
        if (!p.getHomeCountry().equals(a.getCountry()) && !c.isAbroadEnabled()) return "ABROAD_OFF";
        if (a.getBilledAmount().compareTo(p.getPerTransactionLimit()) > 0) return "ABOVE_TRANSACTION_LIMIT";
        List<CardAuthorisation> today = authRepository.findByCardIdAndStatusInAndCreatedAtAfter(c.getId(),
                EnumSet.of(CardAuthorisation.Status.APPROVED, CardAuthorisation.Status.CLEARED), LocalDate.now().atStartOfDay());
        BigDecimal spent = today.stream().map(x -> x.getClearedAmount() != null ? x.getClearedAmount() : x.getBilledAmount()).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (spent.add(a.getBilledAmount()).compareTo(c.getDailyLimit()) > 0) return "DAILY_LIMIT";
        if (a.getChannel() == CardAuthorisation.CardChannel.ATM) {
            BigDecimal cash = today.stream().filter(x -> x.getChannel() == CardAuthorisation.CardChannel.ATM)
                    .map(x -> x.getClearedAmount() != null ? x.getClearedAmount() : x.getBilledAmount()).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (cash.add(a.getBilledAmount()).compareTo(c.getAtmDailyLimit()) > 0) return "ATM_DAILY_LIMIT";
        }
        return null;
    }

    private Map<String, Object> processorIssue(CardProgram p, Map<String, Object> body) {
        try {
            HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(p.getProcessorUrl() + "/cards")).timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build(), HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 != 2) throw new AfriException("The processor refused the card: HTTP " + res.statusCode(), ResponseEnum.VALIDATION_ERROR);
            // PCI DSS: a card number must never reach us, not even in a log
            if (Pan.containsPan(res.body())) {
                log.error("CARD_PROCESSOR_SENT_PAN for {}: answer discarded", body.get("reference"));
                throw new AfriException("The processor's answer contained a card number and was discarded; ask it to send the token only", ResponseEnum.VALIDATION_ERROR);
            }
            @SuppressWarnings("unchecked") Map<String, Object> out = JSON.readValue(res.body(), Map.class);
            return out;
        } catch (AfriException e) {
            throw e;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new AfriException("The card processor did not answer: " + e.getClass().getSimpleName(), ResponseEnum.VALIDATION_ERROR);
        }
    }

    private CardAuthorisation authorisation(CardProgram p, String cardToken, String authId) {
        if (blank(cardToken) || blank(authId)) throw new AfriException("Give the card token and the authorisation id", ResponseEnum.VALIDATION_ERROR);
        Card c = cardRepository.findByTenantIdAndProcessorToken(p.getTenantId(), cardToken).orElseThrow(() -> new AfriException("Card not found", ResponseEnum.NOT_FOUND));
        return authRepository.findByCardIdAndAuthId(c.getId(), authId).orElseThrow(() -> new AfriException("Authorisation not found", ResponseEnum.NOT_FOUND));
    }

    private static AuthResponse answer(CardAuthorisation a) {
        return new AuthResponse(a.getAuthId(), a.getStatus() == CardAuthorisation.Status.DECLINED ? "DECLINED" : "APPROVED", a.getDeclineReason(), a.getAuthCode());
    }

    private Card mine(UUID tenantId, UUID customerId, UUID cardId) {
        return cardRepository.findById(cardId).filter(c -> c.getTenantId().equals(tenantId) && c.getCustomerId().equals(customerId))
                .orElseThrow(() -> new AfriException("Card not found", ResponseEnum.NOT_FOUND));
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
