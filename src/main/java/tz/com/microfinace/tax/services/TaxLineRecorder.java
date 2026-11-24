package tz.com.microfinace.tax.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import tz.com.microfinace.accounting.entities.GlAccount;
import tz.com.microfinace.accounting.entities.JournalEntry;
import tz.com.microfinace.accounting.entities.JournalLine;
import tz.com.microfinace.accounting.repositories.GlAccountRepository;
import tz.com.microfinace.accounting.repositories.JournalEntryRepository;
import tz.com.microfinace.accounting.repositories.JournalLineRepository;
import tz.com.microfinace.accounting.services.AccountingEvent;
import tz.com.microfinace.tax.entities.TaxLine;
import tz.com.microfinace.tax.entities.TaxRule;
import tz.com.microfinace.tax.repositories.TaxLineRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * Stores the tax lines of every posting that charged or withheld tax (BP-57): each journal line on a tax account (under
 * 2300) that says what it was charged on. Runs in the posting's transaction, so a posting and its tax lines commit
 * together. Withholding accounts (under 2310) give withholding lines; the others VAT or excise as the rules say. Manual
 * journals on tax accounts carry no base and stay out: the monthly return shows them as differences to explain.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TaxLineRecorder {
    static final String TAX_ROOT = "2300", WITHHOLDING_ROOT = "2310", PAYMENT_EVENT = "TAX_RETURN_PAID";
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final JournalEntryRepository entryRepository;
    private final JournalLineRepository lineRepository;
    private final GlAccountRepository accountRepository;
    private final TaxLineRepository taxLineRepository;
    private final TaxEngine engine;
    private final EInvoicing eInvoicing;

    @EventListener
    public void on(AccountingEvent e) {
        if (e.type() != AccountingEvent.Type.JOURNAL_POSTED) return;
        List<JournalLine> lines = lineRepository.findByEntryIdOrderByLineNo(e.id());
        if (lines.stream().noneMatch(l -> l.getTaxBase() != null)) return;
        if (taxLineRepository.existsByJournalEntryId(e.id())) return;
        JournalEntry entry = entryRepository.findById(e.id()).orElseThrow();
        if (PAYMENT_EVENT.equals(entry.getEventType())) return;
        Map<UUID, GlAccount> accounts = new HashMap<>();
        accountRepository.findByTenantIdOrderByCode(entry.getTenantId()).forEach(a -> accounts.put(a.getId(), a));
        List<TaxLine> recorded = new ArrayList<>();
        for (JournalLine l : lines) {
            GlAccount a = accounts.get(l.getGlAccountId());
            if (l.getTaxBase() == null || a == null || !under(a, TAX_ROOT, accounts)) continue;
            BigDecimal tax = nz(l.getCredit()).subtract(nz(l.getDebit()));
            if (tax.signum() == 0) continue;
            BigDecimal baseTax = nz(l.getBaseCredit()).subtract(nz(l.getBaseDebit()));
            BigDecimal taxable = l.getTaxBase().abs().multiply(BigDecimal.valueOf(tax.signum()));
            Map<TaxRule.TaxType, BigDecimal> split;
            if (under(a, WITHHOLDING_ROOT, accounts)) {
                split = Map.of(TaxRule.TaxType.WITHHOLDING, BigDecimal.ONE);
            } else {
                Map<TaxRule.TaxType, BigDecimal> rates = engine.indirectRates(entry.getTenantId(), l.getProductId(), entry.getBusinessDate());
                split = rates.isEmpty() ? Map.of(TaxRule.TaxType.VAT, BigDecimal.ONE) : shares(rates); // the product's own rate: VAT unless a rule says otherwise
            }
            BigDecimal taxLeft = tax, baseLeft = baseTax;
            int k = 0;
            for (Map.Entry<TaxRule.TaxType, BigDecimal> s : split.entrySet()) {
                boolean last = ++k == split.size(); // the last type takes the remainder, so the lines add up to the posting
                BigDecimal part = last ? taxLeft : scale(tax.multiply(s.getValue())), basePart = last ? baseLeft : scale(baseTax.multiply(s.getValue()));
                taxLeft = taxLeft.subtract(part);
                baseLeft = baseLeft.subtract(basePart);
                TaxLine t = new TaxLine();
                t.setTenantId(entry.getTenantId());
                t.setJournalEntryId(entry.getId());
                t.setEntryNo(entry.getEntryNo());
                t.setLineNo(l.getLineNo());
                t.setBusinessDate(entry.getBusinessDate());
                t.setPeriod(entry.getBusinessDate().toString().substring(0, 7));
                t.setEventType(entry.getEventType());
                t.setAccountCode(a.getCode());
                t.setTaxType(s.getKey());
                t.setCurrency(l.getCurrency());
                t.setTaxAmount(scale(part));
                t.setBaseTaxAmount(scale(basePart));
                t.setTaxableAmount(taxable);
                t.setRate(taxable.signum() == 0 ? null : t.getTaxAmount().multiply(HUNDRED).divide(taxable, 4, RoundingMode.HALF_UP));
                t.setCustomerId(l.getCustomerId());
                t.setProductId(l.getProductId());
                t.setCreatedBy(e.actorId());
                recorded.add(t);
            }
        }
        if (recorded.isEmpty()) return;
        taxLineRepository.saveAll(recorded);
        eInvoicing.receiptFor(entry, recorded);
    }

    /** Rate shares that add to one (VAT 16 and excise 20 split a combined 36% tax line 16/36 and 20/36). */
    private static Map<TaxRule.TaxType, BigDecimal> shares(Map<TaxRule.TaxType, BigDecimal> rates) {
        BigDecimal total = rates.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<TaxRule.TaxType, BigDecimal> out = new EnumMap<>(TaxRule.TaxType.class);
        rates.forEach((k, v) -> out.put(k, v.divide(total, 10, RoundingMode.HALF_UP)));
        return out;
    }

    static boolean under(GlAccount a, String rootCode, Map<UUID, GlAccount> accounts) {
        for (GlAccount x = a; x != null; x = x.getParentId() == null ? null : accounts.get(x.getParentId())) {
            if (rootCode.equals(x.getCode())) return true;
        }
        return false;
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static BigDecimal scale(BigDecimal v) {
        return v.setScale(4, RoundingMode.HALF_UP);
    }
}
