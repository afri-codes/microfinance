package tz.com.microfinace.remittances.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.accounting.services.FxBalancer;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.accounting.services.ReportService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.compliance.services.TransactionMonitor;
import tz.com.microfinace.customer.dto.CustomerKycView;
import tz.com.microfinace.customer.services.CustomerService;
import tz.com.microfinace.eod.services.SubledgerSource;
import tz.com.microfinace.fxReference.services.FxRates;
import tz.com.microfinace.kyc.services.CustomerRiskDirectory;
import tz.com.microfinace.loans.dto.RepaymentRequest;
import tz.com.microfinace.loans.services.LoanBook;
import tz.com.microfinace.loans.services.LoanService;
import tz.com.microfinace.openBanking.entities.ApiClient;
import tz.com.microfinace.openBanking.repositories.ApiClientRepository;
import tz.com.microfinace.openBanking.services.Webhooks;
import tz.com.microfinace.payment.services.NameMatcher;
import tz.com.microfinace.remittances.entities.Remittance;
import tz.com.microfinace.remittances.entities.RemittancePartner;
import tz.com.microfinace.remittances.repositories.RemittancePartnerRepository;
import tz.com.microfinace.remittances.repositories.RemittanceRepository;
import tz.com.microfinace.savings.dto.TransactionRequest;
import tz.com.microfinace.savings.services.SavingsDirectory;
import tz.com.microfinace.savings.services.SavingsService;

import java.math.BigDecimal;
import java.math.MathContext;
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
 * Cross-border remittances (BP-59, FR-FIN-15). Inbound, from a partner: the money is booked as received (Dr partner
 * settlement; Cr remittances awaiting credit, in the sent currency); payment transparency (FATF R.16) is checked
 * (names and accounts always, address and date of birth from USD 1,000 equivalent); the beneficiary must match the
 * account holder; both parties are screened. Then it is converted at the approved rate and credited to the savings
 * account or the loan, or held: for data (a request for information goes to the partner; a sender that keeps leaving
 * data out is raised to compliance) or for compliance's review of a screening match, which releases or returns it.
 * Outbound: the originator's data comes from the customer's KYC record, a second person approves, the customer's
 * account is debited (amount at the approved rate plus the fee) and the partner is instructed.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class Remittances implements SubledgerSource {
    static final BigDecimal R16_THRESHOLD_USD = new BigDecimal("1000");
    static final BigDecimal NAME_MATCH = new BigDecimal("0.80");
    static final int GAPS_TO_ESCALATE = 3;
    static final String FEE_INCOME = "4260";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RemittancePartnerRepository partnerRepository;
    private final RemittanceRepository remittanceRepository;
    private final SavingsService savingsService;
    private final SavingsDirectory savingsDirectory;
    private final LoanService loanService;
    private final CustomerService customerService;
    private final CustomerRiskDirectory riskDirectory;
    private final TransactionMonitor monitor;
    private final FxRates fxRates;
    private final FxBalancer fxBalancer;
    private final PostingService postingService;
    private final GlAccountDirectory glAccounts;
    private final ReportService reportService;
    private final ApiClientRepository clientRepository;
    private final Webhooks webhooks;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    @PersistenceContext
    private EntityManager entityManager;

    /** A party to the transfer (R.16): name and account always; address and date of birth from the threshold. */
    public record Party(String name, String account, String address, LocalDate dateOfBirth, String idNumber, String country) {
    }

    public record PartnerRequest(String name, String licenceRef, String country, String clientId, String settlementAccount, List<String> currencies,
                                 String endpointUrl, BigDecimal feeFlat, BigDecimal feePercent, UUID branchId) {
    }

    public record Inbound(String reference, String uetr, BigDecimal amount, String currency, Party originator, Party beneficiary, String purpose,
                          Remittance.Instruction instruction) {
    }

    public record Outbound(UUID accountId, UUID partnerId, BigDecimal amount, String currency, Party beneficiary, String purpose) {
    }

    public record View(Remittance remittance, Party originator, Party beneficiary) {
    }

    // ---------------------------------------------------------------- partners (staff)

    @Transactional
    public RemittancePartner propose(PartnerRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || blank(r.name()) || blank(r.licenceRef()) || blank(r.country()) || blank(r.clientId()) || r.currencies() == null || r.currencies().isEmpty()
                || r.branchId() == null) {
            throw new AfriException("Give the partner's name, licence, country, its partner client, the currencies and the branch that books it", ResponseEnum.VALIDATION_ERROR);
        }
        clientRepository.findByClientId(r.clientId().trim()).orElseThrow(() -> new AfriException("Partner client " + r.clientId() + " is not registered", ResponseEnum.NOT_FOUND));
        RemittancePartner p = new RemittancePartner();
        p.setTenantId(tenantId);
        p.setName(r.name().trim());
        p.setLicenceRef(r.licenceRef().trim());
        p.setCountry(r.country().trim().toUpperCase(Locale.ROOT));
        p.setClientId(r.clientId().trim());
        if (!blank(r.settlementAccount())) p.setSettlementAccount(r.settlementAccount().trim());
        p.setCurrencies(String.join(" ", r.currencies().stream().map(c -> c.trim().toUpperCase(Locale.ROOT)).toList()));
        p.setEndpointUrl(blank(r.endpointUrl()) ? null : r.endpointUrl().trim().replaceAll("/+$", ""));
        if (r.feeFlat() != null) p.setFeeFlat(r.feeFlat());
        if (r.feePercent() != null) p.setFeePercent(r.feePercent());
        p.setBranchId(r.branchId());
        p.setProposedBy(ctx.userId());
        p.setCreatedBy(ctx.userId());
        return partnerRepository.save(p);
    }

    @Transactional
    public RemittancePartner decide(UUID id, RemittancePartner.Status to, AuthContext ctx) {
        RemittancePartner p = partnerRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Partner not found", ResponseEnum.NOT_FOUND));
        if (to == RemittancePartner.Status.ACTIVE && p.getStatus() == RemittancePartner.Status.PROPOSED) {
            AccessChangeRequest.requireDifferent(p.getProposedBy(), ctx.userId());
            p.setApprovedBy(ctx.userId());
            p.setApprovedAt(LocalDateTime.now());
            for (String code : List.of(p.getSettlementAccount(), LoanBook.REMITTANCES_AWAITING, FEE_INCOME)) glAccounts.ensureDefaultAccount(p.getTenantId(), code, ctx.userId());
        } else if (!(to == RemittancePartner.Status.SUSPENDED && p.getStatus() == RemittancePartner.Status.ACTIVE)
                && !(to == RemittancePartner.Status.ACTIVE && p.getStatus() == RemittancePartner.Status.SUSPENDED)) {
            throw new AfriException("The partner is " + p.getStatus() + " and cannot become " + to, ResponseEnum.VALIDATION_ERROR);
        }
        p.setStatus(to);
        return partnerRepository.save(p);
    }

    @Transactional(readOnly = true)
    public List<RemittancePartner> partners(AuthContext ctx) {
        return partnerRepository.findByTenantIdOrderByName(requireTenant(ctx));
    }

    @Transactional(readOnly = true)
    public RemittancePartner partnerOf(UUID tenantId, ApiClient client) {
        return partnerRepository.findFirstByTenantIdAndClientIdAndStatus(tenantId, client.getClientId(), RemittancePartner.Status.ACTIVE)
                .orElseThrow(() -> new AfriException("You are not an active remittance partner of this institution", ResponseEnum.FORBIDDEN));
    }

    // ---------------------------------------------------------------- inbound (partner API)

    /** A remittance from the partner: booked as received, then credited or held. Idempotent by the partner's reference. */
    @Transactional
    public View receive(RemittancePartner p, Inbound r) {
        if (r == null || blank(r.reference()) || r.amount() == null || r.amount().signum() <= 0 || blank(r.currency()) || r.originator() == null || r.beneficiary() == null) {
            throw new AfriException("Give your reference, a positive amount, the currency, the originator and the beneficiary", ResponseEnum.VALIDATION_ERROR);
        }
        Optional<Remittance> seen = remittanceRepository.findByPartnerIdAndDirectionAndReference(p.getId(), Remittance.Direction.INBOUND, r.reference().trim());
        if (seen.isPresent()) return view(seen.get());
        String currency = r.currency().trim().toUpperCase(Locale.ROOT);
        if (!Arrays.asList(p.getCurrencies().split(" ")).contains(currency)) throw new AfriException("This partner sends " + p.getCurrencies(), ResponseEnum.VALIDATION_ERROR);
        Remittance m = new Remittance();
        m.setTenantId(p.getTenantId());
        m.setRemittanceNo(DocumentNumbers.next("RMI", no -> remittanceRepository.existsByTenantIdAndRemittanceNo(p.getTenantId(), no)));
        m.setPartnerId(p.getId());
        m.setDirection(Remittance.Direction.INBOUND);
        m.setReference(r.reference().trim());
        m.setUetr(blank(r.uetr()) ? null : r.uetr().trim());
        m.setAmount(r.amount().setScale(2, RoundingMode.HALF_UP));
        m.setCurrency(currency);
        m.setPurpose(blank(r.purpose()) ? null : truncate(r.purpose().trim(), 200));
        m.setInstruction(r.instruction() == null ? Remittance.Instruction.SAVINGS : r.instruction());
        m.setParties(json(r.originator()), json(r.beneficiary()));
        m.setStatus(Remittance.Status.HELD_INFORMATION);
        m = remittanceRepository.save(m);
        // the partner has paid it into its settlement balance with us: Dr partner settlement; Cr remittances awaiting credit
        postingService.post(new PostingService.Posting(m.getTenantId(), "REMITTANCE_RECEIVED:" + m.getId(), "REMITTANCE_RECEIVED", LocalDate.now(),
                "Remittance " + m.getRemittanceNo() + " from " + p.getName() + " (" + m.getReference() + ")", currency,
                List.of(PostingService.Line.debit(p.getSettlementAccount(), p.getBranchId(), m.getAmount()),
                        PostingService.Line.credit(LoanBook.REMITTANCES_AWAITING, p.getBranchId(), m.getAmount())), null));
        return view(evaluate(m, p, r.originator(), r.beneficiary()));
    }

    /** The partner answers a request for information: the parties are replaced and checked again. */
    @Transactional
    public View supplement(RemittancePartner p, String reference, Party originator, Party beneficiary) {
        Remittance m = remittanceRepository.findByPartnerIdAndDirectionAndReference(p.getId(), Remittance.Direction.INBOUND, reference)
                .orElseThrow(() -> new AfriException("Remittance not found", ResponseEnum.NOT_FOUND));
        if (m.getStatus() != Remittance.Status.HELD_INFORMATION) throw new AfriException("The remittance is " + m.getStatus(), ResponseEnum.VALIDATION_ERROR);
        Party o = originator != null ? originator : party(m.getOriginatorJson()), b = beneficiary != null ? beneficiary : party(m.getBeneficiaryJson());
        m.setParties(json(o), json(b));
        return view(evaluate(m, p, o, b));
    }

    @Transactional(readOnly = true)
    public View partnerView(RemittancePartner p, String reference, Remittance.Direction direction) {
        return view(remittanceRepository.findByPartnerIdAndDirectionAndReference(p.getId(), direction, reference)
                .orElseThrow(() -> new AfriException("Remittance not found", ResponseEnum.NOT_FOUND)));
    }

    /** R.16, the beneficiary, screening; then credited, or held with a request for information or for compliance. */
    Remittance evaluate(Remittance m, RemittancePartner p, Party originator, Party beneficiary) {
        List<String> missing = missing(m, originator, beneficiary);
        m.setR16Complete(missing.isEmpty());
        m.setMissingData(missing.isEmpty() ? null : truncate(String.join("; ", missing), 500));
        List<String> notes = new ArrayList<>();
        // the beneficiary is looked up even while data is missing: an escalation is raised on the customer it names
        if (beneficiary != null && !blank(beneficiary.account())) {
            resolveBeneficiary(m, beneficiary, missing);
            m.setMissingData(missing.isEmpty() ? null : truncate(String.join("; ", missing), 500));
        }
        if (missing.isEmpty()) {
            for (Party party : List.of(originator, beneficiary)) {
                riskDirectory.screenName(m.getTenantId(), party.name()).stream().findFirst().ifPresent(h -> notes.add("\"" + party.name() + "\" resembles "
                        + h.matchedName() + " on " + h.listName() + " (" + h.category() + ", " + h.score() + ")"));
            }
        }
        if (!missing.isEmpty()) {
            m.setStatus(Remittance.Status.HELD_INFORMATION);
            m.setInformationRequests(m.getInformationRequests() + 1);
            m = remittanceRepository.save(m);
            escalateIfRepeated(m, p, originator);
            notify(p, "remittance.information_requested", Map.of("reference", m.getReference(), "remittanceNo", m.getRemittanceNo(), "missing", missing));
            log.info("REMITTANCE_HELD {} from {}: {}", m.getRemittanceNo(), p.getName(), missing);
            return m;
        }
        if (!notes.isEmpty()) {
            m.setStatus(Remittance.Status.HELD_SCREENING);
            m.setScreeningNotes(truncate(String.join("; ", notes), 1000));
            log.warn("REMITTANCE_SCREENING {} from {}: {}", m.getRemittanceNo(), p.getName(), notes);
            return remittanceRepository.save(m); // the partner is told nothing (no tipping-off)
        }
        return credit(m, p, originator, null);
    }

    /** Converted at the approved rate and paid into the account or the loan; the partner is told. */
    Remittance credit(Remittance m, RemittancePartner p, Party originator, UUID actorId) {
        AuthContext system = new AuthContext(actorId, m.getTenantId(), null, "SYSTEM");
        String target = m.getInstruction() == Remittance.Instruction.LOAN_REPAYMENT ? loanCurrency(m.getTargetId()) : savingsDirectory.balance(m.getTenantId(), m.getTargetId())
                .map(SavingsDirectory.AccountBalance::currency).orElseThrow();
        LocalDate today = LocalDate.now();
        BigDecimal amount = m.getAmount();
        if (!target.equals(m.getCurrency())) { // BP-53: at the published rate less the spread; Dr awaiting (sent currency); Cr awaiting (account currency)
            FxRates.Conversion fx = fxRates.convert(m.getTenantId(), today, m.getAmount(), m.getCurrency(), target);
            List<PostingService.Line> lines = new ArrayList<>(List.of(
                    new PostingService.Line(LoanBook.REMITTANCES_AWAITING, p.getBranchId(), m.getAmount(), null, null, m.getCustomerId(), "Remittance in " + m.getCurrency(),
                            m.getCurrency(), null, null),
                    new PostingService.Line(LoanBook.REMITTANCES_AWAITING, p.getBranchId(), null, fx.converted(), null, m.getCustomerId(), "Converted to " + target,
                            target, null, null)));
            postingService.post(new PostingService.Posting(m.getTenantId(), "REMITTANCE_FX:" + m.getId(), "REMITTANCE_CONVERTED", today,
                    "Remittance " + m.getRemittanceNo() + " converted at " + fx.rate().toPlainString(), target,
                    fxBalancer.balance(m.getTenantId(), today, target, lines, p.getBranchId(), actorId), actorId));
            amount = fx.converted();
            m.setFxRate(fx.rate());
        }
        String narration = "Remittance from " + originator.name() + " via " + p.getName();
        UUID txn = m.getInstruction() == Remittance.Instruction.LOAN_REPAYMENT
                ? loanService.repay(m.getTargetId(), new RepaymentRequest(amount, tz.com.microfinace.loans.entities.Channel.REMITTANCE, m.getRemittanceNo(), narration),
                "REMITTANCE:" + m.getId(), system).getId()
                : savingsService.deposit(m.getTargetId(), new TransactionRequest(amount, tz.com.microfinace.savings.entities.Channel.REMITTANCE, m.getRemittanceNo(), narration,
                null, null, null, originator.name()), "REMITTANCE:" + m.getId(), system).getId();
        m.setSettledAmount(amount);
        m.setSettledCurrency(target);
        m.setTransactionId(txn);
        m.setStatus(Remittance.Status.CREDITED);
        m = remittanceRepository.save(m);
        notify(p, "remittance.credited", Map.of("reference", m.getReference(), "remittanceNo", m.getRemittanceNo(), "creditedAmount", amount, "currency", target));
        log.info("REMITTANCE_CREDITED {} {} {} -> {} {}", m.getRemittanceNo(), m.getAmount(), m.getCurrency(), amount, target);
        return m;
    }

    // ---------------------------------------------------------------- compliance (staff)

    /** A screening match reviewed: a false match is released and credited; a true one is returned (and reported through AML). */
    @Transactional
    public View decide(UUID id, boolean release, String reason, AuthContext ctx) {
        Remittance m = find(id, ctx);
        if (blank(reason)) throw new AfriException("Give the reason", ResponseEnum.VALIDATION_ERROR);
        RemittancePartner p = partnerRepository.findById(m.getPartnerId()).orElseThrow();
        if (release) {
            if (m.getStatus() != Remittance.Status.HELD_SCREENING) throw new AfriException("Only a remittance held for screening is released", ResponseEnum.VALIDATION_ERROR);
            m.setDecidedBy(ctx.userId());
            m.setDecidedAt(LocalDateTime.now());
            m.setDecisionReason(truncate(reason.trim(), 500));
            return view(credit(m, p, party(m.getOriginatorJson()), ctx.userId()));
        }
        if (m.getDirection() != Remittance.Direction.INBOUND || (m.getStatus() != Remittance.Status.HELD_SCREENING && m.getStatus() != Remittance.Status.HELD_INFORMATION)) {
            throw new AfriException("Only a held inbound remittance is returned", ResponseEnum.VALIDATION_ERROR);
        }
        postingService.post(new PostingService.Posting(m.getTenantId(), "REMITTANCE_RETURNED:" + m.getId(), "REMITTANCE_RETURNED", LocalDate.now(),
                "Remittance " + m.getRemittanceNo() + " returned to " + p.getName(), m.getCurrency(),
                List.of(PostingService.Line.debit(LoanBook.REMITTANCES_AWAITING, p.getBranchId(), m.getAmount()),
                        PostingService.Line.credit(p.getSettlementAccount(), p.getBranchId(), m.getAmount())), ctx.userId()));
        m.setStatus(Remittance.Status.RETURNED);
        m.setDecidedBy(ctx.userId());
        m.setDecidedAt(LocalDateTime.now());
        m.setDecisionReason(truncate(reason.trim(), 500));
        m = remittanceRepository.save(m);
        notify(p, "remittance.returned", Map.of("reference", m.getReference(), "remittanceNo", m.getRemittanceNo()));
        return view(m);
    }

    @Transactional(readOnly = true)
    public List<Remittance> remittances(Remittance.Status status, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        return remittanceRepository.findTop200ByTenantIdAndStatusInOrderByCreatedAtDesc(tenantId, status == null ? EnumSet.allOf(Remittance.Status.class) : EnumSet.of(status));
    }

    @Transactional(readOnly = true)
    public View get(UUID id, AuthContext ctx) {
        return view(find(id, ctx));
    }

    // ---------------------------------------------------------------- outbound (staff, for the customer)

    /** Recorded for the customer; the originator's data comes from KYC; the fee and the rate are quoted now. */
    @Transactional
    public View send(Outbound r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.accountId() == null || r.partnerId() == null || r.amount() == null || r.amount().signum() <= 0 || blank(r.currency()) || r.beneficiary() == null) {
            throw new AfriException("Give the customer's account, the partner, the amount and currency to send, and the beneficiary", ResponseEnum.VALIDATION_ERROR);
        }
        RemittancePartner p = partnerRepository.findByIdAndTenantId(r.partnerId(), tenantId).filter(x -> x.getStatus() == RemittancePartner.Status.ACTIVE)
                .orElseThrow(() -> new AfriException("No active partner", ResponseEnum.NOT_FOUND));
        String currency = r.currency().trim().toUpperCase(Locale.ROOT);
        if (!Arrays.asList(p.getCurrencies().split(" ")).contains(currency)) throw new AfriException(p.getName() + " sends " + p.getCurrencies(), ResponseEnum.VALIDATION_ERROR);
        UUID customerId = savingsDirectory.customerOf(tenantId, r.accountId());
        CustomerKycView c = customerService.getForKyc(tenantId, customerId);
        String accountNo = entityManager.createQuery("select a.accountNo from SavingsAccount a where a.id = :id", String.class).setParameter("id", r.accountId()).getSingleResult();
        String country = entityManager.createQuery("select t.countryCode from Tenant t where t.id = :id", String.class).setParameter("id", tenantId).getSingleResult();
        Party originator = new Party(c.displayName(), accountNo, address(customerId), c.dateOfBirth(), c.idNumber(), country);
        Remittance m = new Remittance();
        m.setTenantId(tenantId);
        m.setRemittanceNo(DocumentNumbers.next("RMO", no -> remittanceRepository.existsByTenantIdAndRemittanceNo(tenantId, no)));
        m.setReference(m.getRemittanceNo());
        m.setPartnerId(p.getId());
        m.setDirection(Remittance.Direction.OUTBOUND);
        m.setAmount(r.amount().setScale(2, RoundingMode.HALF_UP));
        m.setCurrency(currency);
        m.setPurpose(blank(r.purpose()) ? null : truncate(r.purpose().trim(), 200));
        m.setTargetId(r.accountId());
        m.setCustomerId(customerId);
        List<String> missing = missing(m, originator, r.beneficiary());
        if (!missing.isEmpty()) throw new AfriException("Payment transparency data is missing: " + String.join("; ", missing), ResponseEnum.VALIDATION_ERROR);
        m.setR16Complete(true);
        m.setParties(json(originator), json(r.beneficiary()));
        String accountCurrency = savingsDirectory.balance(tenantId, r.accountId()).map(SavingsDirectory.AccountBalance::currency).orElseThrow();
        FxRates.Conversion cost = accountCurrency.equals(currency) ? null : fxRates.costOf(tenantId, LocalDate.now(), m.getAmount(), currency, accountCurrency);
        BigDecimal principal = cost == null ? m.getAmount() : cost.converted();
        BigDecimal fee = p.getFeeFlat().add(principal.multiply(p.getFeePercent(), MathContext.DECIMAL64).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP));
        m.setFxRate(cost == null ? null : cost.rate());
        m.setFee(fee);
        m.setSettledAmount(principal.add(fee));
        m.setSettledCurrency(accountCurrency);
        List<String> hits = new ArrayList<>();
        riskDirectory.screenName(tenantId, r.beneficiary().name()).stream().findFirst().ifPresent(h -> hits.add("\"" + r.beneficiary().name() + "\" resembles "
                + h.matchedName() + " on " + h.listName() + " (" + h.category() + ")"));
        m.setScreeningNotes(hits.isEmpty() ? null : String.join("; ", hits));
        m.setStatus(Remittance.Status.PENDING_APPROVAL);
        m.setCreatedBy(ctx.userId());
        return view(remittanceRepository.save(m));
    }

    /**
     * A second person approves: the customer's account is debited (the converted amount and the fee), the amount goes
     * to the partner's settlement balance in the sent currency, and the partner is instructed.
     */
    @Transactional
    public View approveOutbound(UUID id, boolean approve, String reason, AuthContext ctx) {
        Remittance m = find(id, ctx);
        if (m.getStatus() != Remittance.Status.PENDING_APPROVAL) throw new AfriException("The remittance is " + m.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(m.getCreatedBy(), ctx.userId());
        m.setDecidedBy(ctx.userId());
        m.setDecidedAt(LocalDateTime.now());
        m.setDecisionReason(blank(reason) ? null : truncate(reason.trim(), 500));
        if (!approve) {
            m.setStatus(Remittance.Status.REJECTED);
            return view(remittanceRepository.save(m));
        }
        if (m.getScreeningNotes() != null && blank(reason)) {
            throw new AfriException("The beneficiary resembles a listed name: record why it is not the same person to approve", ResponseEnum.VALIDATION_ERROR);
        }
        RemittancePartner p = partnerRepository.findById(m.getPartnerId()).orElseThrow();
        Party beneficiary = party(m.getBeneficiaryJson());
        // the customer pays principal and fee into remittances awaiting (account currency); real-time AML runs on the withdrawal
        var t = savingsService.withdraw(m.getTargetId(), new TransactionRequest(m.getSettledAmount(), tz.com.microfinace.savings.entities.Channel.REMITTANCE,
                m.getRemittanceNo(), "Remittance to " + beneficiary.name() + " via " + p.getName(), null, null, null, beneficiary.name()), "REMITTANCE:" + m.getId(), ctx);
        if (!"POSTED".equals(String.valueOf(t.getStatus()))) {
            throw new AfriException("The withdrawal is " + t.getStatus() + " (approval or compliance review); send the remittance once it is posted", ResponseEnum.VALIDATION_ERROR);
        }
        m.setTransactionId(t.getId());
        LocalDate today = LocalDate.now();
        BigDecimal principal = m.getSettledAmount().subtract(m.getFee());
        List<PostingService.Line> lines = new ArrayList<>(List.of(
                new PostingService.Line(LoanBook.REMITTANCES_AWAITING, p.getBranchId(), m.getSettledAmount(), null, null, m.getCustomerId(), "Remittance and fee",
                        m.getSettledCurrency(), null, null),
                new PostingService.Line(FEE_INCOME, p.getBranchId(), null, m.getFee(), null, m.getCustomerId(), "Remittance fee", m.getSettledCurrency(), null, null),
                new PostingService.Line(p.getSettlementAccount(), p.getBranchId(), null, m.getAmount(), null, m.getCustomerId(), "Sent through " + p.getName(),
                        m.getCurrency(), null, null)));
        if (m.getFee().signum() == 0) lines.remove(1);
        postingService.post(new PostingService.Posting(m.getTenantId(), "REMITTANCE_SENT:" + m.getId(), "REMITTANCE_SENT", today,
                "Remittance " + m.getRemittanceNo() + " sent via " + p.getName(), m.getSettledCurrency(),
                principal.equals(m.getAmount()) && m.getCurrency().equals(m.getSettledCurrency()) ? lines
                        : fxBalancer.balance(m.getTenantId(), today, m.getSettledCurrency(), lines, p.getBranchId(), ctx.userId()), ctx.userId()));
        m.setStatus(Remittance.Status.SENT);
        m = remittanceRepository.save(m);
        instruct(p, m, party(m.getOriginatorJson()), beneficiary);
        return view(m);
    }

    /** The partner reports the outcome of an outbound remittance; a failure refunds the customer in full. */
    @Transactional
    public View outcome(RemittancePartner p, String reference, boolean paid, String reason) {
        Remittance m = remittanceRepository.findByPartnerIdAndDirectionAndReference(p.getId(), Remittance.Direction.OUTBOUND, reference)
                .orElseThrow(() -> new AfriException("Remittance not found", ResponseEnum.NOT_FOUND));
        if (m.getStatus() != Remittance.Status.SENT) return view(m); // reported again: the same answer
        if (paid) {
            m.setStatus(Remittance.Status.PAID);
            return view(remittanceRepository.save(m));
        }
        LocalDate today = LocalDate.now();
        List<PostingService.Line> lines = new ArrayList<>(List.of(
                new PostingService.Line(p.getSettlementAccount(), p.getBranchId(), m.getAmount(), null, null, m.getCustomerId(), "Not paid by " + p.getName(),
                        m.getCurrency(), null, null),
                new PostingService.Line(FEE_INCOME, p.getBranchId(), m.getFee().signum() > 0 ? m.getFee() : null, null, null, m.getCustomerId(), "Fee refunded",
                        m.getSettledCurrency(), null, null),
                new PostingService.Line(LoanBook.REMITTANCES_AWAITING, p.getBranchId(), null, m.getSettledAmount(), null, m.getCustomerId(), "Refund to the customer",
                        m.getSettledCurrency(), null, null)));
        if (m.getFee().signum() == 0) lines.remove(1);
        postingService.post(new PostingService.Posting(m.getTenantId(), "REMITTANCE_FAILED:" + m.getId(), "REMITTANCE_FAILED", today,
                "Remittance " + m.getRemittanceNo() + " not paid: " + (reason == null ? "" : reason), m.getSettledCurrency(),
                fxBalancer.balance(m.getTenantId(), today, m.getSettledCurrency(), lines, p.getBranchId(), null), null));
        savingsService.deposit(m.getTargetId(), new TransactionRequest(m.getSettledAmount(), tz.com.microfinace.savings.entities.Channel.REMITTANCE, m.getRemittanceNo(),
                "Refund: remittance " + m.getRemittanceNo() + " not paid", null, null, null, null), "REMITTANCE_REFUND:" + m.getId(),
                new AuthContext(null, m.getTenantId(), null, "SYSTEM"));
        m.setStatus(Remittance.Status.FAILED);
        m.setDecisionReason(reason == null ? null : truncate(reason, 500));
        return view(remittanceRepository.save(m));
    }

    // ---------------------------------------------------------------- reconciliation: remittances awaiting credit

    @Override
    public String name() {
        return "Remittances awaiting credit";
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> balancesByLedgerAccount(UUID tenantId) {
        Map<String, BigDecimal> out = new TreeMap<>();
        for (Remittance m : remittanceRepository.findByTenantIdAndStatusIn(tenantId, EnumSet.of(Remittance.Status.HELD_INFORMATION, Remittance.Status.HELD_SCREENING))) {
            out.merge(LoanBook.REMITTANCES_AWAITING + "|" + m.getCurrency(), m.getAmount(), BigDecimal::add);
        }
        return out;
    }

    @Override
    public boolean debitNormal() {
        return false;
    }

    // ---------------------------------------------------------------- helpers

    /** FATF R.16: names and accounts always; the originator's address and date of birth from USD 1,000 equivalent. */
    List<String> missing(Remittance m, Party originator, Party beneficiary) {
        List<String> missing = new ArrayList<>();
        if (originator == null || blank(originator.name())) missing.add("originator name");
        if (originator == null || blank(originator.account())) missing.add("originator account or unique reference");
        if (beneficiary == null || blank(beneficiary.name())) missing.add("beneficiary name");
        if (beneficiary == null || blank(beneficiary.account())) missing.add("beneficiary account");
        if (originator != null && aboveThreshold(m)) {
            if (blank(originator.address())) missing.add("originator address (from USD 1,000)");
            if (originator.dateOfBirth() == null) missing.add("originator date of birth (from USD 1,000)");
        }
        return missing;
    }

    private boolean aboveThreshold(Remittance m) {
        if ("USD".equals(m.getCurrency()) || "EUR".equals(m.getCurrency())) return m.getAmount().compareTo(R16_THRESHOLD_USD) >= 0;
        try {
            return m.getAmount().multiply(fxRates.mid(LocalDate.now(), m.getCurrency(), "USD")).compareTo(R16_THRESHOLD_USD) >= 0;
        } catch (RuntimeException e) {
            return true; // no rate to tell: ask for the full data
        }
    }

    /** The account or loan the beneficiary's account number names, held by someone whose name matches. */
    private void resolveBeneficiary(Remittance m, Party b, List<String> missing) {
        UUID customer;
        if (m.getInstruction() == Remittance.Instruction.LOAN_REPAYMENT) {
            Object[] loan = entityManager.createQuery("select l.id, l.customerId from Loan l where l.tenantId = :t and l.loanNo = :n"
                    + " and l.status = tz.com.microfinace.loans.entities.LoanStatus.ACTIVE", Object[].class)
                    .setParameter("t", m.getTenantId()).setParameter("n", b.account().trim()).getResultList().stream().findFirst().orElse(null);
            if (loan == null) {
                missing.add("beneficiary account: no active loan " + b.account());
                return;
            }
            m.setTargetId((UUID) loan[0]);
            customer = (UUID) loan[1];
        } else {
            Optional<UUID> account = savingsDirectory.accountIdByNumber(m.getTenantId(), b.account().trim());
            if (account.isEmpty()) {
                missing.add("beneficiary account: no account " + b.account());
                return;
            }
            m.setTargetId(account.get());
            customer = savingsDirectory.customerOf(m.getTenantId(), account.get());
        }
        m.setCustomerId(customer);
        String holder = customerService.getForKyc(m.getTenantId(), customer).displayName();
        if (NameMatcher.score(holder, b.name()).compareTo(NAME_MATCH) < 0) missing.add("beneficiary name: it does not match the account holder");
    }

    /** A sender that keeps leaving data out is raised to compliance (an AML alert on the beneficiary). */
    private void escalateIfRepeated(Remittance m, RemittancePartner p, Party originator) {
        long gaps = remittanceRepository.countByPartnerIdAndDirectionAndR16CompleteFalseAndCreatedAtAfter(p.getId(), Remittance.Direction.INBOUND, LocalDateTime.now().minusDays(30));
        if (gaps < GAPS_TO_ESCALATE || m.isEscalated()) return;
        m.setEscalated(true);
        remittanceRepository.save(m);
        if (m.getCustomerId() != null) {
            monitor.check(new TransactionMonitor.Check(m.getTenantId(), m.getCustomerId(), "R16:" + m.getId(), "REMITTANCE_INBOUND", false, "REMITTANCE", m.getAmount(),
                    m.getCurrency(), m.getRemittanceNo(), p.getName(), null, Set.of("R16_GAPS"), null));
        }
        log.warn("REMITTANCE_R16_ESCALATED {}: {} remittances from {} with missing data in 30 days", m.getRemittanceNo(), gaps, p.getName());
    }

    private void instruct(RemittancePartner p, Remittance m, Party originator, Party beneficiary) {
        if (p.getEndpointUrl() == null) return;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("reference", m.getReference());
        body.put("amount", m.getAmount());
        body.put("currency", m.getCurrency());
        body.put("purpose", m.getPurpose());
        body.put("originator", originator);
        body.put("beneficiary", beneficiary);
        try {
            HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(p.getEndpointUrl() + "/remittances")).timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build(), HttpResponse.BodyHandlers.ofString());
            log.info("REMITTANCE_INSTRUCTED {} to {}: {}", m.getRemittanceNo(), p.getName(), res.statusCode());
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            log.warn("REMITTANCE_INSTRUCTION {} to {} failed: {}; the partner can still pick it up", m.getRemittanceNo(), p.getName(), e.getMessage());
        }
    }

    private void notify(RemittancePartner p, String type, Map<String, Object> data) {
        clientRepository.findByClientId(p.getClientId()).ifPresent(client -> webhooks.send(client, type, data));
    }

    private String address(UUID customerId) {
        // the street line is encrypted: read through the entity
        return entityManager.createQuery("select a from CustomerAddress a where a.customer.id = :c order by a.primaryAddress desc", tz.com.microfinace.customer.entities.CustomerAddress.class)
                .setParameter("c", customerId).getResultList().stream()
                .map(a -> (a.getLine() == null ? "" : a.getLine()) + ", " + (a.getCity() == null ? "" : a.getCity()) + ", " + (a.getCountryCode() == null ? "" : a.getCountryCode()))
                .filter(s -> !s.replace(",", "").isBlank()).findFirst().orElse(null);
    }

    private String loanCurrency(UUID loanId) {
        return entityManager.createQuery("select l.currency from Loan l where l.id = :id", String.class).setParameter("id", loanId).getSingleResult();
    }

    private Remittance find(UUID id, AuthContext ctx) {
        return remittanceRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Remittance not found", ResponseEnum.NOT_FOUND));
    }

    private View view(Remittance m) {
        return new View(m, party(m.getOriginatorJson()), party(m.getBeneficiaryJson()));
    }

    private static String json(Party p) {
        return JSON.writeValueAsString(p);
    }

    private static Party party(String json) {
        return json == null ? null : JSON.readValue(json, Party.class);
    }

    private static String truncate(String s, int n) {
        return s == null || s.length() <= n ? s : s.substring(0, n);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
