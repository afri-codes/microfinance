package tz.com.microfinace.cards.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.cards.entities.*;
import tz.com.microfinace.cards.repositories.*;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.eod.services.SubledgerSource;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.savings.entities.TransactionType;
import tz.com.microfinace.savings.services.SavingsDirectory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Card fees, merchant refunds and disputes (E-44).
 * <ul>
 * <li>Fees from the programme: issuance, annual (each card year after the first), ATM withdrawal and a percentage on
 * payments in another currency; charged to the card's account (Dr savings, Cr card fee income); if the account cannot
 * pay, the fee stays UNPAID and is tried again daily. A fee is waived on a second person's approval (refunded when charged).</li>
 * <li>Refunds sent by the processor credit the customer (Dr card scheme settlement, Cr savings) and net its next settlement.</li>
 * <li>Disputes: staff open one on a cleared payment within the scheme's window, it goes to the processor, and a second
 * person may credit the customer provisionally (Dr chargebacks receivable 1395). WON: the processor gives the amount back
 * through its next settlement; LOST: the provisional credit is taken back as far as the account allows, the rest written
 * off (Dr customer refunds and compensation 5480).</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CardOperations implements SubledgerSource {
    public static final String CARD_FEE_INCOME = "4260", CHARGEBACKS_RECEIVABLE = "1395", LOSSES = "5480";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final CardProgramRepository programRepository;
    private final CardRepository cardRepository;
    private final CardAuthorisationRepository authRepository;
    private final CardFeeRepository feeRepository;
    private final CardRefundRepository refundRepository;
    private final CardDisputeRepository disputeRepository;
    private final SavingsDirectory savings;
    private final PostingService postingService;
    private final GlAccountDirectory glAccounts;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public record RefundRequest(String cardToken, String refundId, String originalAuthId, BigDecimal amount, String currency, String merchant) {
    }

    public record DisputeRequest(UUID authorisationId, CardDispute.Reason reason, BigDecimal amount, String description, UUID evidenceFileId) {
    }

    public record Outcome(String disputeNo, Boolean won, String note) {
    }

    // ---------------------------------------------------------------- fees

    /** Charges a fee of the programme to the card's account once per reference; UNPAID when the account cannot pay now. */
    @Transactional
    public Optional<CardFee> charge(Card c, CardFee.Type type, BigDecimal amount, String reference) {
        if (amount == null || amount.signum() <= 0) return Optional.empty();
        Optional<CardFee> seen = feeRepository.findByTenantIdAndReference(c.getTenantId(), reference);
        if (seen.isPresent()) return seen;
        glAccounts.ensureDefaultAccount(c.getTenantId(), CARD_FEE_INCOME, null);
        CardFee f = new CardFee();
        f.setTenantId(c.getTenantId());
        f.setCardId(c.getId());
        f.setType(type);
        f.setAmount(amount.setScale(2, RoundingMode.HALF_UP));
        f.setReference(reference);
        f.setStatus(CardFee.Status.UNPAID);
        f = feeRepository.save(f); // the id names the charge, so it is saved first
        collect(c, f);
        return Optional.of(feeRepository.save(f));
    }

    /** After a payment is cleared: the ATM fee and the foreign transaction fee. */
    @Transactional
    public void afterClearing(CardProgram p, Card c, CardAuthorisation a) {
        if (a.getChannel() == CardAuthorisation.CardChannel.ATM) charge(c, CardFee.Type.ATM_WITHDRAWAL, p.getAtmWithdrawalFee(), "ATM:" + a.getId());
        String accountCurrency = savings.balance(c.getTenantId(), c.getAccountId()).map(SavingsDirectory.AccountBalance::currency).orElse(a.getCurrency());
        if (p.getForeignFeePercent() != null && !accountCurrency.equals(a.getCurrency()) && a.getClearedAmount() != null) {
            charge(c, CardFee.Type.FOREIGN_TRANSACTION, a.getClearedAmount().multiply(p.getForeignFeePercent()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP),
                    "FX:" + a.getId());
        }
    }

    /** Scheduled run of {@link #dailyFees()} on one pod at a time (ShedLock cannot lock a method that returns a value). */
    @Scheduled(cron = "${cards.fee-cron:0 20 5 * * *}")
    @SchedulerLock(name = "cardFees", lockAtMostFor = "PT30M")
    @Transactional
    public void scheduledDailyFees() {
        dailyFees();
    }

    /** Daily: annual fees for card years that began, and unpaid fees tried again. */
    @Transactional
    public int dailyFees() {
        int n = 0;
        LocalDate today = LocalDate.now();
        for (CardProgram p : programRepository.findAll()) {
            if (!p.isEnabled() || p.getAnnualFee() == null || p.getAnnualFee().signum() <= 0) continue;
            for (Card c : cardRepository.findByTenantIdAndStatusIn(p.getTenantId(), EnumSet.of(Card.Status.ACTIVE, Card.Status.BLOCKED))) {
                LocalDate from = c.getAnnualFeeFrom() != null ? c.getAnnualFeeFrom() : c.getCreatedAt().toLocalDate(); // the first year is the issuance fee's
                if (today.isBefore(from.plusYears(1))) continue;
                LocalDate next = from.plusYears(1);
                charge(c, CardFee.Type.ANNUAL, p.getAnnualFee(), "ANNUAL:" + c.getId() + ":" + next);
                c.setAnnualFeeFrom(next);
                cardRepository.save(c);
                n++;
            }
        }
        for (CardFee f : feeRepository.findByStatus(CardFee.Status.UNPAID)) {
            cardRepository.findById(f.getCardId()).ifPresent(c -> collect(c, f));
            feeRepository.save(f);
        }
        return n;
    }

    @Transactional
    public CardFee requestWaiver(UUID feeId, String note, AuthContext ctx) {
        CardFee f = fee(feeId, ctx);
        if (f.getStatus() == CardFee.Status.WAIVED || f.getWaiverRequestedBy() != null) throw new AfriException("The fee is " + f.getStatus() + " or a waiver is asked", ResponseEnum.VALIDATION_ERROR);
        if (note == null || note.isBlank()) throw new AfriException("Give the reason", ResponseEnum.VALIDATION_ERROR);
        f.setWaiverRequestedBy(ctx.userId());
        f.setNote(note.trim());
        return feeRepository.save(f);
    }

    /** By someone other than who asked: a charged fee is refunded (Dr fee income, Cr savings). */
    @Transactional
    public CardFee approveWaiver(UUID feeId, AuthContext ctx) {
        CardFee f = fee(feeId, ctx);
        if (f.getWaiverRequestedBy() == null || f.getStatus() == CardFee.Status.WAIVED) throw new AfriException("No waiver is waiting for this fee", ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(f.getWaiverRequestedBy(), ctx.userId());
        if (f.getStatus() == CardFee.Status.CHARGED) {
            Card c = cardRepository.findById(f.getCardId()).orElseThrow();
            savings.adjust(f.getTenantId(), new SavingsDirectory.Adjustment(c.getAccountId(), true, f.getAmount(), CARD_FEE_INCOME, TransactionType.ADJUSTMENT,
                    "CARD_FEE_WAIVED", "Card fee waived: " + f.getType(), "CARD_FEE_WAIVED:" + f.getId()), ctx.userId());
        }
        f.setStatus(CardFee.Status.WAIVED);
        f.setWaivedBy(ctx.userId());
        return feeRepository.save(f);
    }

    @Transactional(readOnly = true)
    public List<CardFee> fees(UUID cardId, AuthContext ctx) {
        Card c = cardRepository.findByIdAndTenantId(cardId, requireTenant(ctx)).orElseThrow(() -> new AfriException("Card not found", ResponseEnum.NOT_FOUND));
        return feeRepository.findByCardIdOrderByCreatedAtDesc(c.getId());
    }

    private void collect(Card c, CardFee f) {
        if (f.getStatus() != CardFee.Status.UNPAID) return;
        if (savings.available(c.getTenantId(), c.getAccountId()).compareTo(f.getAmount()) < 0) return; // tried again tomorrow
        try {
            f.setTransactionId(savings.adjust(c.getTenantId(), new SavingsDirectory.Adjustment(c.getAccountId(), false, f.getAmount(), CARD_FEE_INCOME, TransactionType.FEE,
                    "CARD_FEE", "Card fee " + f.getType().name().toLowerCase().replace('_', ' ') + " (card " + c.getLast4() + ")", "CARD_FEE:" + f.getId() + ":" + f.getReference()), null));
            f.setStatus(CardFee.Status.CHARGED);
        } catch (AfriException e) {
            log.info("CARD_FEE {} on card {} stays unpaid: {}", f.getType(), c.getCardNo(), e.getMessage());
        }
    }

    // ---------------------------------------------------------------- refunds (from the processor)

    @Transactional
    public CardRefund refund(CardProgram p, RefundRequest r) {
        if (r == null || r.cardToken() == null || r.refundId() == null || r.refundId().isBlank() || r.amount() == null || r.amount().signum() <= 0) {
            throw new AfriException("Give the card token, your refund id and a positive amount", ResponseEnum.VALIDATION_ERROR);
        }
        Card c = cardRepository.findByTenantIdAndProcessorToken(p.getTenantId(), r.cardToken()).orElseThrow(() -> new AfriException("Card not found", ResponseEnum.NOT_FOUND));
        Optional<CardRefund> seen = refundRepository.findByCardIdAndRefundId(c.getId(), r.refundId());
        if (seen.isPresent()) return seen.get();
        String currency = savings.balance(p.getTenantId(), c.getAccountId()).map(SavingsDirectory.AccountBalance::currency).orElseThrow();
        if (r.currency() != null && !currency.equalsIgnoreCase(r.currency())) throw new AfriException("Refunds are sent in the account's currency, " + currency, ResponseEnum.VALIDATION_ERROR);
        if (r.originalAuthId() != null) {
            CardAuthorisation a = authRepository.findByCardIdAndAuthId(c.getId(), r.originalAuthId()).orElseThrow(() -> new AfriException("The refunded payment is not known", ResponseEnum.NOT_FOUND));
            if (a.getClearedAmount() == null || r.amount().compareTo(a.getClearedAmount()) > 0) throw new AfriException("A refund is at most the cleared payment", ResponseEnum.VALIDATION_ERROR);
        }
        CardRefund f = new CardRefund();
        f.setTenantId(p.getTenantId());
        f.setCardId(c.getId());
        f.setRefundId(r.refundId().trim());
        f.setOriginalAuthId(r.originalAuthId());
        f.setAmount(r.amount());
        f.setCurrency(currency);
        f.setMerchant(r.merchant() == null ? null : r.merchant().trim().substring(0, Math.min(120, r.merchant().trim().length())));
        f = refundRepository.save(f);
        f.setTransactionId(savings.adjust(p.getTenantId(), new SavingsDirectory.Adjustment(c.getAccountId(), true, f.getAmount(), LoanBook.CARD_SETTLEMENT, TransactionType.ADJUSTMENT,
                "CARD_REFUND", "Card refund " + (f.getMerchant() == null ? "" : f.getMerchant()) + " (card " + c.getLast4() + ")", "CARD_REFUND:" + f.getId()), null));
        return refundRepository.save(f);
    }

    // ---------------------------------------------------------------- disputes

    @Transactional
    public CardDispute open(DisputeRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.authorisationId() == null || r.reason() == null || r.description() == null || r.description().isBlank()) {
            throw new AfriException("Give the payment, the reason and what the customer says", ResponseEnum.VALIDATION_ERROR);
        }
        CardAuthorisation a = authRepository.findById(r.authorisationId()).filter(x -> x.getTenantId().equals(tenantId))
                .orElseThrow(() -> new AfriException("Card payment not found", ResponseEnum.NOT_FOUND));
        if (a.getStatus() != CardAuthorisation.Status.CLEARED) throw new AfriException("Only a cleared payment is disputed; this one is " + a.getStatus(), ResponseEnum.VALIDATION_ERROR);
        CardProgram p = programRepository.findByTenantId(tenantId).orElseThrow();
        int window = p.getDisputeWindowDays() == null ? 120 : p.getDisputeWindowDays();
        LocalDateTime cleared = a.getClearedAt() != null ? a.getClearedAt() : a.getUpdatedAt();
        if (cleared != null && cleared.plusDays(window).isBefore(LocalDateTime.now())) throw new AfriException("The " + window + "-day dispute window has passed", ResponseEnum.VALIDATION_ERROR);
        if (disputeRepository.existsByAuthorisationIdAndStatus(a.getId(), CardDispute.Status.OPEN)) throw new AfriException("This payment is already disputed", ResponseEnum.VALIDATION_ERROR);
        BigDecimal amount = r.amount() == null ? a.getClearedAmount() : r.amount();
        if (amount.signum() <= 0 || amount.compareTo(a.getClearedAmount()) > 0) throw new AfriException("Dispute at most the cleared " + a.getClearedAmount().toPlainString(), ResponseEnum.VALIDATION_ERROR);
        Card c = cardRepository.findById(a.getCardId()).orElseThrow();
        CardDispute d = new CardDispute();
        d.setTenantId(tenantId);
        d.setDisputeNo(DocumentNumbers.next("CBK", no -> disputeRepository.existsByTenantIdAndDisputeNo(tenantId, no)));
        d.setAuthorisationId(a.getId());
        d.setCardId(c.getId());
        d.setAmount(amount);
        d.setCurrency(savings.balance(tenantId, c.getAccountId()).map(SavingsDirectory.AccountBalance::currency).orElseThrow());
        d.setReason(r.reason());
        d.setDescription(r.description().trim());
        d.setEvidenceFileId(r.evidenceFileId());
        d.setOpenedBy(ctx.userId());
        d.setCreatedBy(ctx.userId());
        d = disputeRepository.save(d);
        d.setProcessorCaseRef(sendToProcessor(p, c, a, d));
        return disputeRepository.save(d);
    }

    /** A second person credits the customer while the dispute runs (Dr chargebacks receivable, Cr savings). */
    @Transactional
    public CardDispute provisionalCredit(UUID id, AuthContext ctx) {
        CardDispute d = dispute(id, ctx);
        if (d.getStatus() != CardDispute.Status.OPEN || d.getProvisionalCreditTx() != null) throw new AfriException("Only an open dispute without a credit gets one", ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(d.getOpenedBy(), ctx.userId());
        glAccounts.ensureDefaultAccount(d.getTenantId(), CHARGEBACKS_RECEIVABLE, ctx.userId());
        Card c = cardRepository.findById(d.getCardId()).orElseThrow();
        d.setProvisionalCreditTx(savings.adjust(d.getTenantId(), new SavingsDirectory.Adjustment(c.getAccountId(), true, d.getAmount(), CHARGEBACKS_RECEIVABLE, TransactionType.ADJUSTMENT,
                "CARD_DISPUTE_CREDIT", "Provisional credit, dispute " + d.getDisputeNo(), "CBK_CREDIT:" + d.getId()), ctx.userId()));
        d.setProvisionalCreditBy(ctx.userId());
        return disputeRepository.save(d);
    }

    /** From the processor's API, by dispute number. */
    @Transactional
    public CardDispute processorOutcome(CardProgram p, Outcome o) {
        if (o == null || o.disputeNo() == null || o.won() == null) throw new AfriException("Give the dispute number and whether it was won", ResponseEnum.VALIDATION_ERROR);
        CardDispute d = disputeRepository.findByTenantIdAndDisputeNo(p.getTenantId(), o.disputeNo()).orElseThrow(() -> new AfriException("Dispute not found", ResponseEnum.NOT_FOUND));
        if (d.getStatus() != CardDispute.Status.OPEN) return d; // already decided: idempotent
        return decide(d, o.won(), o.note(), null);
    }

    /** By staff (other than who opened it), e.g. from the processor's letter. */
    @Transactional
    public CardDispute staffOutcome(UUID id, boolean won, String note, AuthContext ctx) {
        CardDispute d = dispute(id, ctx);
        if (d.getStatus() != CardDispute.Status.OPEN) throw new AfriException("The dispute is " + d.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(d.getOpenedBy(), ctx.userId());
        if (note == null || note.isBlank()) throw new AfriException("Give the processor's decision reference", ResponseEnum.VALIDATION_ERROR);
        return decide(d, won, note, ctx.userId());
    }

    @Transactional(readOnly = true)
    public List<CardDispute> disputes(AuthContext ctx) {
        return disputeRepository.findTop200ByTenantIdOrderByCreatedAtDesc(requireTenant(ctx));
    }

    private CardDispute decide(CardDispute d, boolean won, String note, UUID actorId) {
        Card c = cardRepository.findById(d.getCardId()).orElseThrow();
        CardProgram p = programRepository.findByTenantId(d.getTenantId()).orElseThrow();
        if (won) {
            if (d.getProvisionalCreditTx() != null) { // the customer has it already: the receivable is settled by the processor
                postingService.post(new PostingService.Posting(d.getTenantId(), "CBK_WON:" + d.getId(), "CARD_CHARGEBACK_WON", LocalDate.now(),
                        "Chargeback won " + d.getDisputeNo(), d.getCurrency(), List.of(PostingService.Line.debit(LoanBook.CARD_SETTLEMENT, p.getBranchId(), d.getAmount()),
                        PostingService.Line.credit(CHARGEBACKS_RECEIVABLE, p.getBranchId(), d.getAmount())), actorId));
            } else {
                savings.adjust(d.getTenantId(), new SavingsDirectory.Adjustment(c.getAccountId(), true, d.getAmount(), LoanBook.CARD_SETTLEMENT, TransactionType.ADJUSTMENT,
                        "CARD_CHARGEBACK", "Chargeback " + d.getDisputeNo(), "CBK_WON:" + d.getId()), actorId);
            }
            d.setStatus(CardDispute.Status.WON);
        } else {
            if (d.getProvisionalCreditTx() != null) { // taken back as far as the account allows; the rest is the institution's loss
                BigDecimal back = savings.available(d.getTenantId(), c.getAccountId()).min(d.getAmount());
                if (back.signum() > 0) {
                    savings.adjust(d.getTenantId(), new SavingsDirectory.Adjustment(c.getAccountId(), false, back, CHARGEBACKS_RECEIVABLE, TransactionType.ADJUSTMENT,
                            "CARD_DISPUTE_REVERSED", "Dispute " + d.getDisputeNo() + " lost: provisional credit reversed", "CBK_LOST:" + d.getId()), actorId);
                }
                BigDecimal loss = d.getAmount().subtract(back);
                if (loss.signum() > 0) {
                    glAccounts.ensureDefaultAccount(d.getTenantId(), LOSSES, actorId);
                    postingService.post(new PostingService.Posting(d.getTenantId(), "CBK_LOSS:" + d.getId(), "CARD_DISPUTE_LOSS", LocalDate.now(),
                            "Dispute " + d.getDisputeNo() + " lost; provisional credit not recoverable", d.getCurrency(),
                            List.of(PostingService.Line.debit(LOSSES, p.getBranchId(), loss), PostingService.Line.credit(CHARGEBACKS_RECEIVABLE, p.getBranchId(), loss)), actorId));
                    d.setWrittenOff(loss);
                }
            }
            d.setStatus(CardDispute.Status.LOST);
        }
        d.setDecidedAt(LocalDateTime.now());
        d.setDecidedBy(actorId);
        d.setOutcomeNote(note == null || note.isBlank() ? null : note.trim());
        log.info("CARD_DISPUTE {} {}", d.getDisputeNo(), d.getStatus());
        return disputeRepository.save(d);
    }

    private String sendToProcessor(CardProgram p, Card c, CardAuthorisation a, CardDispute d) {
        try {
            HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(p.getProcessorUrl() + "/disputes")).timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("disputeNo", d.getDisputeNo(),
                            "cardToken", c.getProcessorToken(), "authId", a.getAuthId(), "amount", d.getAmount(), "reason", d.getReason().name())))).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 != 2) {
                log.warn("CARD_DISPUTE {} not taken by the processor: HTTP {}", d.getDisputeNo(), res.statusCode());
                return null;
            }
            return JSON.readTree(res.body()).path("caseRef").asString(null);
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            log.warn("CARD_DISPUTE {} not sent to the processor: {}", d.getDisputeNo(), e.getMessage());
            return null;
        }
    }

    // ---------------------------------------------------------------- reconciliation: provisional credits outstanding

    @Override
    public String name() {
        return "Card chargebacks receivable";
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId) {
        Map<String, BigDecimal> out = new TreeMap<>();
        for (CardDispute d : disputeRepository.findByTenantIdAndStatusIn(tenantId, EnumSet.of(CardDispute.Status.OPEN))) {
            if (d.getProvisionalCreditTx() != null) out.merge(CHARGEBACKS_RECEIVABLE + "|" + d.getCurrency(), d.getAmount(), BigDecimal::add);
        }
        return out;
    }

    @Override
    public boolean debitNormal() {
        return true;
    }

    private CardFee fee(UUID id, AuthContext ctx) {
        return feeRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Fee not found", ResponseEnum.NOT_FOUND));
    }

    private CardDispute dispute(UUID id, AuthContext ctx) {
        return disputeRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Dispute not found", ResponseEnum.NOT_FOUND));
    }

    private static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
