package tz.com.microfinace.tax.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.accounting.entities.FiscalPeriod;
import tz.com.microfinace.accounting.entities.JournalStatus;
import tz.com.microfinace.accounting.entities.PeriodStatus;
import tz.com.microfinace.accounting.repositories.FiscalPeriodRepository;
import tz.com.microfinace.accounting.services.PostingService;
import tz.com.microfinace.accounting.services.ReportService;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fieldOps.services.OrgUnitDirectory;
import tz.com.microfinace.tax.entities.TaxLine;
import tz.com.microfinace.tax.entities.TaxReturn;
import tz.com.microfinace.tax.entities.TaxRule;
import tz.com.microfinace.tax.repositories.FiscalReceiptRepository;
import tz.com.microfinace.tax.repositories.TaxLineRepository;
import tz.com.microfinace.tax.repositories.TaxReturnRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * Monthly tax returns (BP-57): the tax lines of a type for the month, reconciled with the net credit on the tax
 * accounts they were posted to (payments of earlier returns left out). A difference (a manual journal on a tax account,
 * postings from before the tax service) needs an explanation before approval. Approved by someone other than the
 * preparer once the month is closed, filed with the authority's reference, then paid (Dr tax payable, Cr bank).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TaxReturnService {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final TaxReturnRepository returnRepository;
    private final TaxLineRepository lineRepository;
    private final FiscalReceiptRepository receiptRepository;
    private final FiscalPeriodRepository periodRepository;
    private final ReportService reportService;
    private final PostingService postingService;
    private final OrgUnitDirectory orgUnitDirectory;
    @PersistenceContext
    private EntityManager entityManager;

    public record PrepareRequest(String period, TaxRule.TaxType taxType) {
    }

    public record ApproveRequest(String differenceExplanation) {
    }

    public record FileRequest(String reference) {
    }

    public record PayRequest(String bankAccountCode, LocalDate paidOn) {
    }

    @Transactional(readOnly = true)
    public List<TaxReturn> returns(AuthContext ctx) {
        return returnRepository.findByTenantIdOrderByPeriodDesc(TaxEngine.requireTenant(ctx));
    }

    @Transactional(readOnly = true)
    public List<TaxLine> lines(String period, AuthContext ctx) {
        return lineRepository.findByTenantIdAndPeriodOrderByBusinessDate(TaxEngine.requireTenant(ctx), month(period).toString());
    }

    /** Built (or rebuilt while still a draft) from the month's tax lines and the GL. */
    @Transactional
    public TaxReturn prepare(PrepareRequest r, AuthContext ctx) {
        UUID tenantId = TaxEngine.requireTenant(ctx);
        if (r == null || r.taxType() == null) throw new AfriException("Give the month and the tax type", ResponseEnum.VALIDATION_ERROR);
        YearMonth ym = month(r.period());
        if (ym.isAfter(YearMonth.now())) throw new AfriException("The month has not started", ResponseEnum.VALIDATION_ERROR);
        String period = ym.toString();
        TaxReturn t = returnRepository.findByTenantIdAndPeriodAndTaxType(tenantId, period, r.taxType()).orElseGet(TaxReturn::new);
        if (t.getId() != null && t.getStatus() != TaxReturn.Status.DRAFT) throw new AfriException("The return is already " + t.getStatus(), ResponseEnum.VALIDATION_ERROR);
        List<TaxLine> all = lineRepository.findByTenantIdAndPeriodOrderByBusinessDate(tenantId, period);
        List<TaxLine> mine = all.stream().filter(l -> l.getTaxType() == r.taxType()).toList();
        Set<String> accounts = new TreeSet<>();
        mine.forEach(l -> accounts.add(l.getAccountCode()));
        if (accounts.isEmpty()) accounts.add(r.taxType() == TaxRule.TaxType.WITHHOLDING ? TaxLineRecorder.WITHHOLDING_ROOT : "2320");
        BigDecimal tax = mine.stream().map(TaxLine::getBaseTaxAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        // the base in the base currency: each line's base converted as its tax was
        BigDecimal taxable = mine.stream().filter(l -> l.getTaxableAmount() != null && l.getTaxAmount().signum() != 0)
                .map(l -> l.getTaxableAmount().multiply(l.getBaseTaxAmount()).divide(l.getTaxAmount(), 4, RoundingMode.HALF_UP)).reduce(BigDecimal.ZERO, BigDecimal::add);
        // the GL: net credit on those accounts in the month, without the payments of returns; other types sharing the account are on both sides
        BigDecimal gl = glCredit(tenantId, accounts, ym);
        BigDecimal sharedLines = all.stream().filter(l -> accounts.contains(l.getAccountCode())).map(TaxLine::getBaseTaxAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<String, BigDecimal> byEvent = new TreeMap<>(), byAccount = new TreeMap<>();
        mine.forEach(l -> {
            byEvent.merge(l.getEventType(), l.getBaseTaxAmount(), BigDecimal::add);
            byAccount.merge(l.getAccountCode(), l.getBaseTaxAmount(), BigDecimal::add);
        });
        Map<String, Long> receipts = new TreeMap<>();
        receiptRepository.findByTenantIdAndBusinessDateBetweenOrderByBusinessDateDesc(tenantId, ym.atDay(1), ym.atEndOfMonth())
                .forEach(x -> receipts.merge(x.getStatus().name(), 1L, Long::sum));
        Map<String, Object> breakdown = new LinkedHashMap<>();
        breakdown.put("byEvent", byEvent);
        breakdown.put("byAccount", byAccount);
        breakdown.put("accounts", accounts);
        breakdown.put("otherTypesOnTheseAccounts", sharedLines.subtract(tax));
        if (r.taxType() != TaxRule.TaxType.WITHHOLDING) breakdown.put("receipts", receipts);
        t.setTenantId(tenantId);
        t.setPeriod(period);
        t.setTaxType(r.taxType());
        t.setCurrency(reportService.baseCurrency(tenantId));
        t.setTaxableAmount(taxable.setScale(2, RoundingMode.HALF_UP));
        t.setTaxAmount(tax.setScale(2, RoundingMode.HALF_UP));
        t.setLineCount(mine.size());
        t.setGlAmount(gl.setScale(2, RoundingMode.HALF_UP));
        t.setDifference(gl.subtract(sharedLines).setScale(2, RoundingMode.HALF_UP));
        t.setBreakdown(JSON.writeValueAsString(breakdown));
        t.setPreparedBy(ctx.userId());
        return returnRepository.save(t);
    }

    @Transactional
    public TaxReturn approve(UUID id, ApproveRequest r, AuthContext ctx) {
        TaxReturn t = find(id, ctx);
        if (t.getStatus() != TaxReturn.Status.DRAFT) throw new AfriException("The return is " + t.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(t.getPreparedBy(), ctx.userId());
        FiscalPeriod p = periodRepository.findByTenantIdAndPeriod(t.getTenantId(), t.getPeriod()).orElse(null);
        if (p == null || p.getStatus() != PeriodStatus.CLOSED) {
            throw new AfriException("Close " + t.getPeriod() + " first: a return is approved on figures that can no longer change", ResponseEnum.VALIDATION_ERROR);
        }
        if (t.getDifference().signum() != 0) {
            if (r == null || r.differenceExplanation() == null || r.differenceExplanation().isBlank()) {
                throw new AfriException("The GL differs from the tax lines by " + t.getDifference() + ": explain it", ResponseEnum.VALIDATION_ERROR);
            }
            t.setDifferenceExplanation(r.differenceExplanation().trim());
        }
        t.setStatus(TaxReturn.Status.APPROVED);
        t.setApprovedBy(ctx.userId());
        t.setApprovedAt(LocalDateTime.now());
        log.info("Tax return {} {} of tenant {} approved by {}: tax {} {}", t.getPeriod(), t.getTaxType(), t.getTenantId(), ctx.userId(), t.getTaxAmount(), t.getCurrency());
        return returnRepository.save(t);
    }

    @Transactional
    public TaxReturn file(UUID id, FileRequest r, AuthContext ctx) {
        TaxReturn t = find(id, ctx);
        if (t.getStatus() != TaxReturn.Status.APPROVED) throw new AfriException("Only an approved return is filed; it is " + t.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (r == null || r.reference() == null || r.reference().isBlank()) throw new AfriException("Give the authority's acknowledgement reference", ResponseEnum.VALIDATION_ERROR);
        t.setStatus(TaxReturn.Status.FILED);
        t.setFiledReference(r.reference().trim());
        t.setFiledAt(LocalDateTime.now());
        t.setFiledBy(ctx.userId());
        return returnRepository.save(t);
    }

    /** Dr each tax account with what the return holds on it, Cr the bank account paid from. */
    @Transactional
    public TaxReturn pay(UUID id, PayRequest r, AuthContext ctx) {
        TaxReturn t = find(id, ctx);
        if (t.getStatus() != TaxReturn.Status.FILED) throw new AfriException("Pay a filed return; it is " + t.getStatus(), ResponseEnum.VALIDATION_ERROR);
        if (r == null || r.bankAccountCode() == null || r.bankAccountCode().isBlank()) throw new AfriException("Give the bank account paid from", ResponseEnum.VALIDATION_ERROR);
        Map<String, BigDecimal> byAccount = new TreeMap<>();
        lineRepository.findByTenantIdAndPeriodAndTaxType(t.getTenantId(), t.getPeriod(), t.getTaxType())
                .forEach(l -> byAccount.merge(l.getAccountCode(), l.getBaseTaxAmount(), BigDecimal::add));
        BigDecimal total = byAccount.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        if (total.signum() <= 0) throw new AfriException("Nothing to pay", ResponseEnum.VALIDATION_ERROR);
        UUID office = orgUnitDirectory.headOffice(t.getTenantId()).orElse(null);
        List<PostingService.Line> lines = new ArrayList<>();
        byAccount.forEach((code, amount) -> {
            if (amount.signum() != 0) lines.add(PostingService.Line.debit(code, office, amount.setScale(2, RoundingMode.HALF_UP)));
        });
        BigDecimal debits = lines.stream().map(PostingService.Line::debit).reduce(BigDecimal.ZERO, BigDecimal::add);
        lines.add(PostingService.Line.credit(r.bankAccountCode().trim(), office, debits));
        LocalDate on = r.paidOn() == null ? LocalDate.now() : r.paidOn();
        var entry = postingService.post(new PostingService.Posting(t.getTenantId(), TaxLineRecorder.PAYMENT_EVENT + ":" + t.getId(), TaxLineRecorder.PAYMENT_EVENT, on,
                t.getTaxType() + " return " + t.getPeriod() + " paid (" + t.getFiledReference() + ")", null, lines, ctx.userId()));
        t.setStatus(TaxReturn.Status.PAID);
        t.setPaymentEntryId(entry.getId());
        t.setPaidAt(LocalDateTime.now());
        return returnRepository.save(t);
    }

    private BigDecimal glCredit(UUID tenantId, Set<String> accounts, YearMonth ym) {
        BigDecimal v = entityManager.createQuery("select coalesce(sum(l.baseCredit), 0) - coalesce(sum(l.baseDebit), 0) from JournalLine l, JournalEntry e, GlAccount a "
                        + "where l.entryId = e.id and l.glAccountId = a.id and l.tenantId = :t and a.code in :codes and e.status = :posted "
                        + "and l.businessDate between :from and :to and e.eventType <> :paid", BigDecimal.class)
                .setParameter("t", tenantId).setParameter("codes", accounts).setParameter("posted", JournalStatus.POSTED)
                .setParameter("from", ym.atDay(1)).setParameter("to", ym.atEndOfMonth()).setParameter("paid", TaxLineRecorder.PAYMENT_EVENT).getSingleResult();
        return v == null ? BigDecimal.ZERO : v;
    }

    private TaxReturn find(UUID id, AuthContext ctx) {
        return returnRepository.findByIdAndTenantId(id, TaxEngine.requireTenant(ctx)).orElseThrow(() -> new AfriException("Return not found", ResponseEnum.NOT_FOUND));
    }

    private static YearMonth month(String period) {
        try {
            return period == null ? YearMonth.now() : YearMonth.parse(period.trim());
        } catch (DateTimeParseException e) {
            throw new AfriException("Give the month as yyyy-MM", ResponseEnum.VALIDATION_ERROR);
        }
    }
}
