package tz.com.microfinace.reporting.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.services.AuthContext;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

/** CSV exports of the report data (FR-REP): one header row, then one row per record. */
@Service
@RequiredArgsConstructor
public class ReportExports {
    public static final List<String> NAMES = List.of("loan-portfolio", "disbursements", "collections", "savings-balances");
    private final ReportingService reporting;

    @Transactional(readOnly = true)
    public String export(String name, LocalDate from, LocalDate to, UUID branchId, AuthContext ctx) {
        UUID tenantId = ReportingService.requireTenant(ctx);
        LocalDate end = to == null ? LocalDate.now() : to, start = from == null ? end.withDayOfMonth(1) : from;
        List<List<Object>> rows = new ArrayList<>();
        switch (name) {
            case "loan-portfolio" -> {
                rows.add(List.of("loan_no", "branch_id", "officer_id", "product_id", "customer_id", "principal", "disbursed_on", "outstanding_principal", "dpd"));
                reporting.activeLoans(tenantId, branchId).forEach(l -> rows.add(List.of(l.loanNo(), l.branchId(), l.officerId(), l.productId(),
                        l.customerId(), l.principal(), l.disbursedOn(), l.outstanding(), l.dpd())));
            }
            case "disbursements", "collections" -> {
                boolean disbursements = name.equals("disbursements");
                rows.add(disbursements ? List.of("business_date", "loan_no", "branch_id", "officer_id", "product_id", "amount", "channel")
                        : List.of("business_date", "loan_no", "branch_id", "officer_id", "type", "amount", "channel", "interest", "fees", "penalties"));
                reporting.loanTransactions(tenantId, branchId, start, end).stream()
                        .filter(t -> disbursements == t.type().equals("DISBURSEMENT"))
                        .forEach(t -> rows.add(disbursements
                                ? List.of(t.businessDate(), t.loanNo(), t.branchId(), t.officerId(), t.productId(), t.amount(), String.valueOf(t.channel()))
                                : List.of(t.businessDate(), t.loanNo(), t.branchId(), t.officerId(), t.type(), t.amount(), String.valueOf(t.channel()),
                                t.interest(), t.fees(), t.penalties())));
            }
            case "savings-balances" -> {
                rows.add(List.of("account_no", "branch_id", "customer_id", "product_id", "status", "currency", "balance"));
                reporting.savingsAccounts(tenantId, branchId).forEach(s -> rows.add(List.of(s.accountNo(), s.branchId(), s.customerId(), s.productId(),
                        s.status(), s.currency(), s.balance())));
            }
            default -> throw new AfriException("Unknown report " + name + "; available: " + String.join(", ", NAMES), ResponseEnum.NOT_FOUND);
        }
        StringBuilder csv = new StringBuilder();
        rows.forEach(r -> csv.append(String.join(",", r.stream().map(ReportExports::cell).toList())).append("\r\n"));
        return csv.toString();
    }

    /** Quotes cells with separators or quotes, and defuses cells a spreadsheet would run as a formula. */
    static String cell(Object value) {
        String s = value == null ? "" : value.toString();
        if (!s.isEmpty() && Stream.of("=", "+", "-", "@").anyMatch(s::startsWith) && !s.matches("-?\\d+(\\.\\d+)?")) s = "'" + s;
        return s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }
}
