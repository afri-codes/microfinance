package tz.com.microfinace.islamicFinance.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.accounting.services.GlAccountDirectory;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.islamicFinance.entities.MudarabahContract;
import tz.com.microfinace.islamicFinance.entities.MudarabahDeclaration;
import tz.com.microfinace.islamicFinance.repositories.MudarabahContractRepository;
import tz.com.microfinace.islamicFinance.repositories.MudarabahDeclarationRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Mudarabah financing (BP-67 "Musharakah/Mudarabah (profit and loss sharing)"). Proposed, then approved by a second
 * person, who releases the capital (Dr Mudarabah capital 1367, Cr the paying account). Each period the customer declares
 * revenue and expenses with evidence; a second person verifies; then:
 * <ul>
 *   <li>profit: the institution's share is due; when it is paid, Dr the receiving account, Cr profit share income 4180;</li>
 *   <li>loss without negligence: the capital bears it, Dr Mudarabah capital loss 5495, Cr Mudarabah capital 1367;</li>
 *   <li>loss from negligence: the customer owes it; nothing is written down and the capital stays due.</li>
 * </ul>
 * At the end the remaining capital is returned (Dr the receiving account, Cr 1367) and the contract closes.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class Mudarabah {
    static final String CAPITAL = "1367", PROFIT_INCOME = "4180", LOSS = "5495";

    private final MudarabahContractRepository contractRepository;
    private final MudarabahDeclarationRepository declarationRepository;
    private final PostingService postingService;
    private final GlAccountDirectory glAccounts;

    public record ProposeRequest(UUID customerId, UUID branchId, String currency, String venture, BigDecimal capital, BigDecimal institutionSharePercent,
                                 LocalDate startsOn, LocalDate endsOn, String shariaApprovalRef) {
    }

    public record MoneyRequest(String accountCode, String reference) {
    }

    public record DeclareRequest(String period, BigDecimal revenue, BigDecimal expenses, UUID evidenceFileId, String note) {
    }

    @Transactional
    public MudarabahContract propose(ProposeRequest r, AuthContext ctx) {
        UUID tenantId = tenant(ctx);
        if (r == null || r.customerId() == null || r.capital() == null || r.capital().signum() <= 0 || r.institutionSharePercent() == null || r.startsOn() == null
                || r.endsOn() == null || blank(r.venture()) || blank(r.currency())) {
            throw new AfriException("Give the customer, venture, currency, capital, profit share and dates", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.institutionSharePercent().signum() <= 0 || r.institutionSharePercent().compareTo(BigDecimal.valueOf(100)) >= 0) {
            throw new AfriException("The institution's profit share is between 0 and 100 percent", ResponseEnum.VALIDATION_ERROR);
        }
        if (!r.endsOn().isAfter(r.startsOn())) throw new AfriException("The end date is after the start", ResponseEnum.VALIDATION_ERROR);
        if (blank(r.shariaApprovalRef())) throw new AfriException("Give the Sharia board's approval reference", ResponseEnum.VALIDATION_ERROR);
        MudarabahContract c = new MudarabahContract();
        c.setTenantId(tenantId);
        c.setContractNo(DocumentNumbers.next("MD", no -> contractRepository.existsByTenantIdAndContractNo(tenantId, no)));
        c.setCustomerId(r.customerId());
        c.setBranchId(r.branchId());
        c.setCurrency(r.currency().trim().toUpperCase());
        c.setVenture(r.venture().trim());
        c.setCapital(r.capital());
        c.setInstitutionSharePercent(r.institutionSharePercent());
        c.setStartsOn(r.startsOn());
        c.setEndsOn(r.endsOn());
        c.setShariaApprovalRef(r.shariaApprovalRef().trim());
        c.setCreatedBy(ctx.userId());
        return contractRepository.save(c);
    }

    /** A second person approves and the capital is released from the named account. */
    @Transactional
    public MudarabahContract approve(UUID id, boolean approve, MoneyRequest r, AuthContext ctx) {
        MudarabahContract c = contract(id, ctx);
        if (c.getStatus() != MudarabahContract.Status.PROPOSED) throw new AfriException("The contract is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(c.getCreatedBy(), ctx.userId());
        c.setApprovedBy(ctx.userId());
        if (!approve) {
            c.setStatus(MudarabahContract.Status.REJECTED);
            return contractRepository.save(c);
        }
        String from = account(r);
        post(c, "MUDARABAH_CAPITAL:" + c.getId(), "MUDARABAH_CAPITAL", "Mudarabah capital " + c.getContractNo(), CAPITAL, from, c.getCapital(), ctx);
        c.setCapitalOutstanding(c.getCapital());
        c.setStatus(MudarabahContract.Status.ACTIVE);
        return contractRepository.save(c);
    }

    @Transactional
    public MudarabahDeclaration declare(UUID id, DeclareRequest r, AuthContext ctx) {
        MudarabahContract c = active(id, ctx);
        if (r == null || blank(r.period()) || r.revenue() == null || r.expenses() == null || r.revenue().signum() < 0 || r.expenses().signum() < 0) {
            throw new AfriException("Give the period, revenue and expenses", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.evidenceFileId() == null) throw new AfriException("Attach the evidence (accounts, sales records)", ResponseEnum.VALIDATION_ERROR);
        if (declarationRepository.existsByContractIdAndPeriod(c.getId(), r.period().trim())) throw new AfriException("This period is already declared", ResponseEnum.VALIDATION_ERROR);
        MudarabahDeclaration d = new MudarabahDeclaration();
        d.setTenantId(c.getTenantId());
        d.setContractId(c.getId());
        d.setPeriod(r.period().trim());
        d.setRevenue(r.revenue());
        d.setExpenses(r.expenses());
        d.setResult(r.revenue().subtract(r.expenses()));
        d.setInstitutionShare(share(d.getResult(), c.getInstitutionSharePercent()));
        d.setEvidenceFileId(r.evidenceFileId());
        d.setNote(blank(r.note()) ? null : r.note().trim());
        d.setCreatedBy(ctx.userId());
        return declarationRepository.save(d);
    }

    /** The institution's share of a profit: the agreed percentage, rounded to the cent; nothing on a loss. */
    static BigDecimal share(BigDecimal result, BigDecimal percent) {
        return result.signum() <= 0 ? BigDecimal.ZERO : result.multiply(percent).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }

    /** A second person checks the evidence. A loss without negligence is written off the capital now. */
    @Transactional
    public MudarabahDeclaration verify(UUID declarationId, boolean accept, boolean negligence, String note, AuthContext ctx) {
        MudarabahDeclaration d = declaration(declarationId, ctx);
        if (d.getStatus() != MudarabahDeclaration.Status.DECLARED) throw new AfriException("The declaration is " + d.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(d.getCreatedBy(), ctx.userId());
        d.setVerifiedBy(ctx.userId());
        if (!blank(note)) d.setNote(note.trim());
        if (!accept) {
            d.setStatus(MudarabahDeclaration.Status.REJECTED);
            return declarationRepository.save(d);
        }
        d.setNegligence(negligence);
        MudarabahContract c = active(d.getContractId(), ctx);
        if (d.getResult().signum() < 0 && !negligence) {
            BigDecimal loss = d.getResult().negate().min(c.getCapitalOutstanding());
            d.setJournalId(post(c, "MUDARABAH_LOSS:" + d.getId(), "MUDARABAH_LOSS", "Mudarabah loss " + d.getPeriod() + " " + c.getContractNo(), LOSS, CAPITAL, loss, ctx));
            c.setCapitalOutstanding(c.getCapitalOutstanding().subtract(loss));
            contractRepository.save(c);
            d.setStatus(MudarabahDeclaration.Status.SETTLED); // nothing to collect
        } else {
            d.setStatus(d.getInstitutionShare().signum() > 0 || negligence ? MudarabahDeclaration.Status.VERIFIED : MudarabahDeclaration.Status.SETTLED);
        }
        log.info("MUDARABAH {} {} result {} share {} negligence {}", c.getContractNo(), d.getPeriod(), d.getResult(), d.getInstitutionShare(), negligence);
        return declarationRepository.save(d);
    }

    /** The customer pays the institution's profit share. */
    @Transactional
    public MudarabahDeclaration settleProfit(UUID declarationId, MoneyRequest r, AuthContext ctx) {
        MudarabahDeclaration d = declaration(declarationId, ctx);
        if (d.getStatus() != MudarabahDeclaration.Status.VERIFIED || d.getInstitutionShare().signum() <= 0) {
            throw new AfriException("Only a verified profit is settled", ResponseEnum.VALIDATION_ERROR);
        }
        MudarabahContract c = contract(d.getContractId(), ctx);
        d.setJournalId(post(c, "MUDARABAH_PROFIT:" + d.getId(), "MUDARABAH_PROFIT", "Mudarabah profit share " + d.getPeriod() + " " + c.getContractNo(),
                account(r), PROFIT_INCOME, d.getInstitutionShare(), ctx));
        d.setStatus(MudarabahDeclaration.Status.SETTLED);
        return declarationRepository.save(d);
    }

    /** The remaining capital comes back and the contract closes; every declaration must be settled first. */
    @Transactional
    public MudarabahContract close(UUID id, MoneyRequest r, AuthContext ctx) {
        MudarabahContract c = active(id, ctx);
        if (declarationRepository.findByContractIdOrderByPeriod(c.getId()).stream()
                .anyMatch(d -> d.getStatus() == MudarabahDeclaration.Status.DECLARED || d.getStatus() == MudarabahDeclaration.Status.VERIFIED)) {
            throw new AfriException("Settle the open declarations first", ResponseEnum.VALIDATION_ERROR);
        }
        if (c.getCapitalOutstanding().signum() > 0) {
            post(c, "MUDARABAH_CAPITAL_RETURN:" + c.getId(), "MUDARABAH_CAPITAL_RETURN", "Mudarabah capital returned " + c.getContractNo(), account(r), CAPITAL,
                    c.getCapitalOutstanding(), ctx);
        }
        c.setCapitalOutstanding(BigDecimal.ZERO);
        c.setStatus(MudarabahContract.Status.CLOSED);
        c.setClosedOn(LocalDate.now());
        return contractRepository.save(c);
    }

    @Transactional(readOnly = true)
    public List<MudarabahContract> contracts(AuthContext ctx) {
        return contractRepository.findByTenantIdOrderByCreatedAtDesc(tenant(ctx));
    }

    @Transactional(readOnly = true)
    public List<MudarabahDeclaration> declarations(UUID contractId, AuthContext ctx) {
        return declarationRepository.findByContractIdOrderByPeriod(contract(contractId, ctx).getId());
    }

    private UUID post(MudarabahContract c, String key, String type, String description, String debit, String credit, BigDecimal amount, AuthContext ctx) {
        glAccounts.ensureDefaultAccount(c.getTenantId(), debit, ctx.userId());
        glAccounts.ensureDefaultAccount(c.getTenantId(), credit, ctx.userId());
        return postingService.post(new PostingService.Posting(c.getTenantId(), key, type, LocalDate.now(), description, c.getCurrency(), List.of(
                new PostingService.Line(debit, c.getBranchId(), amount, null, null, c.getCustomerId(), c.getContractNo()),
                new PostingService.Line(credit, c.getBranchId(), null, amount, null, c.getCustomerId(), c.getContractNo())), ctx.userId())).getId();
    }

    private MudarabahContract active(UUID id, AuthContext ctx) {
        MudarabahContract c = contract(id, ctx);
        if (c.getStatus() != MudarabahContract.Status.ACTIVE) throw new AfriException("The contract is " + c.getStatus(), ResponseEnum.VALIDATION_ERROR);
        return c;
    }

    private MudarabahContract contract(UUID id, AuthContext ctx) {
        return contractRepository.findByIdAndTenantId(id, tenant(ctx)).orElseThrow(() -> new AfriException("Mudarabah contract not found", ResponseEnum.NOT_FOUND));
    }

    private MudarabahDeclaration declaration(UUID id, AuthContext ctx) {
        MudarabahDeclaration d = declarationRepository.findById(id).orElseThrow(() -> new AfriException("Declaration not found", ResponseEnum.NOT_FOUND));
        if (!d.getTenantId().equals(tenant(ctx))) throw new AfriException("Declaration not found", ResponseEnum.NOT_FOUND);
        return d;
    }

    private static String account(MoneyRequest r) {
        if (r == null || blank(r.accountCode())) throw new AfriException("Name the account the money moves through (bank or cash)", ResponseEnum.VALIDATION_ERROR);
        return r.accountCode().trim();
    }

    private static UUID tenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Mudarabah contracts belong to an institution", ResponseEnum.VALIDATION_ERROR);
        return ctx.tenantId();
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
