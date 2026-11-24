package tz.com.microfinace.accounting.services;

import afriUtils.responses.AfriException;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.accounting.dto.*;
import tz.com.microfinace.accounting.entities.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountingServicesTest {
    private final AccountingFixture f = new AccountingFixture();
    private final LocalDate today = LocalDate.now();
    private final YearMonth lastMonth = YearMonth.from(today).minusMonths(1);

    @Test
    void defaultChartIsLoadedOnceWithRetainedEarnings() {
        int count = f.accounts.size();
        f.chart.ensureDefaultChart(f.tenantId, f.maker.userId());

        assertThat(f.accounts).hasSize(count);
        assertThat(f.account("3200").getSystemAccount()).isEqualTo(SystemAccount.RETAINED_EARNINGS);
        assertThat(f.account("1210").getParentId()).isEqualTo(f.account("1200").getId());
        assertThat(f.chart.getTree(f.maker)).extracting(GlAccountResponse::getCode).containsExactly("1000", "2000", "3000", "4000", "5000");
    }

    @Test
    void accountsGoUnderAHeaderOfTheSameTypeAndAreDeactivatedOnlyWhenEmpty() {
        GlAccountResponse mpesa = f.chart.createAccount(new GlAccountRequest("1141", "M-Pesa float", AccountType.ASSET, f.account("1100").getId(), false, null, null), f.maker);
        assertThat(mpesa.getCode()).isEqualTo("1141");
        assertThatThrownBy(() -> f.chart.createAccount(new GlAccountRequest("2999", "x", AccountType.LIABILITY, f.account("1100").getId(), false, null, null), f.maker))
                .hasMessageContaining("must also be a LIABILITY");
        assertThatThrownBy(() -> f.chart.createAccount(new GlAccountRequest("1142", "x", AccountType.ASSET, f.account("1110").getId(), false, null, null), f.maker))
                .hasMessageContaining("not a header");
        assertThatThrownBy(() -> f.chart.updateAccount(f.account("1100").getId(), new GlAccountUpdateRequest("Cash", f.account("1100").getId(), null), f.maker))
                .hasMessageContaining("under itself");

        f.post(today, "1141", "3100", "500000", f.headOffice);
        assertThatThrownBy(() -> f.chart.deactivateAccount(mpesa.getId(), f.maker)).hasMessageContaining("has a balance of 500000");
        assertThatThrownBy(() -> f.chart.deactivateAccount(f.account("3200").getId(), f.maker)).hasMessageContaining("RETAINED_EARNINGS");
        assertThatThrownBy(() -> f.chart.deactivateAccount(f.account("1100").getId(), f.maker)).hasMessageContaining("sub-accounts first");
    }

    @Test
    void everyProblemOfAJournalIsReportedAtOnce() {
        ManualJournalRequest bad = journal(today,
                line("1210", "1000", null), line("1200", null, "500"), line("9999", null, "100"), line("4100", "10", "10"));

        assertThatThrownBy(() -> f.journals.createManualJournal(bad, f.maker))
                .hasMessageContaining("1200 is a header account")
                .hasMessageContaining("account 9999 does not exist")
                .hasMessageContaining("Line 4: give either a debit or a credit");
        assertThatThrownBy(() -> f.journals.createManualJournal(journal(today, line("5490", "1000", null), line("1130", null, "900")), f.maker))
                .hasMessageContaining("Debits (1000) do not equal credits (900)");
        assertThatThrownBy(() -> f.journals.createManualJournal(journal(today.plusDays(1), line("5490", "1", null), line("1130", null, "1")), f.maker))
                .hasMessageContaining("future");
    }

    @Test
    void aManualJournalIsPostedOnlyByADifferentUser() {
        JournalResponse pending = f.journals.createManualJournal(journal(today, line("5420", "250000", null), line("1130", null, "250000")), f.maker);
        assertThat(pending.getStatus()).isEqualTo(JournalStatus.PENDING_APPROVAL);
        assertThat(f.reports.trialBalance(today, null, f.maker).getRows()).isEmpty(); // nothing counts until posted

        assertThatThrownBy(() -> f.journals.approve(pending.getId(), null, f.maker)).hasMessage("You cannot approve a change you made");
        JournalResponse posted = f.journals.approve(pending.getId(), "Rent for the month", f.checker);

        assertThat(posted.getStatus()).isEqualTo(JournalStatus.POSTED);
        assertThat(posted.getApprovedBy()).isEqualTo(f.checker.userId());
        assertThat(f.reports.trialBalance(today, null, f.maker).getTotalDebit()).isEqualByComparingTo("250000");
    }

    @Test
    void aReversalMirrorsTheOriginalOnceAndNeedsApproval() {
        JournalResponse original = f.journals.approve(f.journals.createManualJournal(
                journal(today, line("5420", "250000", null), line("1130", null, "250000")), f.maker).getId(), null, f.checker);

        JournalResponse reversal = f.journals.requestReversal(original.getId(), "Posted to the wrong branch", f.maker);
        assertThat(reversal.getReversalOfId()).isEqualTo(original.getId());
        assertThat(reversal.getLines()).extracting(JournalLineResponse::getAccountCode, JournalLineResponse::getCredit)
                .contains(org.assertj.core.groups.Tuple.tuple("5420", new BigDecimal("250000")));
        assertThatThrownBy(() -> f.journals.requestReversal(original.getId(), "again", f.maker)).hasMessageContaining("already reversed");

        f.journals.approve(reversal.getId(), null, f.checker);

        assertThat(f.entries.get(original.getId()).getReversedById()).isEqualTo(reversal.getId());
        assertThat(f.reports.trialBalance(today, null, f.maker).getRows()).isEmpty();
    }

    @Test
    void theSameEventIsPostedOnlyOnce() {
        PostingService.Posting deposit = new PostingService.Posting(f.tenantId, "SAVINGS_DEPOSITED:42", "SAVINGS_DEPOSITED", today, "Deposit", null,
                List.of(PostingService.Line.debit("1120", f.branch, new BigDecimal("10000")), PostingService.Line.credit("2110", f.branch, new BigDecimal("10000"))),
                f.maker.userId());

        JournalResponse first = f.posting.post(deposit);
        JournalResponse again = f.posting.post(deposit);

        assertThat(again.getId()).isEqualTo(first.getId());
        assertThat(f.entries).hasSize(1);
    }

    @Test
    void aClosedMonthTakesNoPostingsAndMonthsCloseInOrder() {
        YearMonth twoAgo = lastMonth.minusMonths(1);
        f.post(twoAgo.atDay(5), "1130", "3100", "1000000", f.headOffice);
        f.post(lastMonth.atDay(5), "1130", "3100", "1000", f.headOffice);

        assertThatThrownBy(() -> f.periodsService.close(lastMonth.toString(), f.maker)).hasMessageContaining("close " + twoAgo + " first");
        assertThatThrownBy(() -> f.periodsService.close(YearMonth.from(today).toString(), f.maker)).hasMessageContaining("has not ended");

        JournalResponse late = f.journals.createManualJournal(journal(twoAgo.atDay(20), line("5490", "100", null), line("1130", null, "100")), f.maker);
        assertThatThrownBy(() -> f.periodsService.close(twoAgo.toString(), f.maker)).hasMessageContaining("waiting for approval");
        f.journals.reject(late.getId(), "Wrong month", f.checker);

        f.periodsService.close(twoAgo.toString(), f.maker);
        assertThatThrownBy(() -> f.post(twoAgo.atDay(28), "1130", "3100", "1", f.headOffice)).hasMessageContaining("is closed");

        f.closeChecks.add((t, p) -> Optional.of("end-of-day has not run for " + p.atEndOfMonth()));
        assertThatThrownBy(() -> f.periodsService.close(lastMonth.toString(), f.maker)).hasMessageContaining("end-of-day has not run");
    }

    @Test
    void closingTheLastMonthOfTheYearMovesTheResultToRetainedEarningsPerBranch() {
        f.fiscalYearStartMonth = lastMonth.plusMonths(1).getMonthValue(); // last month ends the fiscal year
        f.post(lastMonth.atDay(3), "1130", "4100", "1000", f.branch);     // income 1000
        f.post(lastMonth.atDay(4), "5410", "1130", "400", f.branch);      // expense 400
        f.post(lastMonth.atDay(4), "5420", "1130", "50", f.headOffice);   // expense 50 at head office

        FiscalPeriodResponse closed = f.periodsService.close(lastMonth.toString(), f.maker);

        JournalEntry yearEnd = f.entries.get(closed.getYearEndEntryId());
        assertThat(yearEnd.getSource()).isEqualTo(JournalSource.YEAR_END);
        Map<String, BigDecimal> retained = f.lines.stream().filter(l -> l.getEntryId().equals(yearEnd.getId()) && l.getGlAccountId().equals(f.account("3200").getId()))
                .collect(Collectors.toMap(l -> l.getOrgUnitId().equals(f.branch) ? "branch" : "head", l -> l.getCredit().subtract(l.getDebit())));
        assertThat(retained.get("branch")).isEqualByComparingTo("600");
        assertThat(retained.get("head")).isEqualByComparingTo("-50");
        // income and expense accounts are now zero; the income statement still shows the year
        FinancialStatement balanceSheet = f.reports.balanceSheet(lastMonth.atEndOfMonth(), null, f.maker);
        assertThat(balanceSheet.getTotals().get("difference")).isEqualByComparingTo("0");
        assertThat(balanceSheet.getSections().get(2).getRows()).extracting(FinancialStatement.Row::getAccountCode).containsExactly("3200");
        assertThat(f.reports.incomeStatement(lastMonth.atDay(1), lastMonth.atEndOfMonth(), null, f.maker).getTotals().get("netProfit"))
                .isEqualByComparingTo("550");

        // reopening undoes the year-end entry; closing again recalculates it
        f.periodsService.reopen(lastMonth.toString(), "Audit adjustment", f.maker);
        assertThat(yearEnd.getReversedById()).isNotNull();
        f.post(lastMonth.atDay(28), "5490", "1130", "50", f.branch);
        FiscalPeriodResponse again = f.periodsService.close(lastMonth.toString(), f.maker);
        BigDecimal branchResult = f.lines.stream().filter(l -> l.getEntryId().equals(again.getYearEndEntryId())
                        && l.getGlAccountId().equals(f.account("3200").getId()) && l.getOrgUnitId().equals(f.branch))
                .map(l -> l.getCredit().subtract(l.getDebit())).findFirst().orElseThrow();
        assertThat(branchResult).isEqualByComparingTo("550");
    }

    @Test
    void onlyTheLatestClosedMonthCanBeReopened() {
        YearMonth twoAgo = lastMonth.minusMonths(1);
        f.periodsService.close(twoAgo.toString(), f.maker);
        f.periodsService.close(lastMonth.toString(), f.maker);

        assertThatThrownBy(() -> f.periodsService.reopen(twoAgo.toString(), "x", f.maker)).hasMessageContaining("Reopen " + lastMonth + " first");
        assertThat(f.periodsService.reopen(lastMonth.toString(), "Late invoice", f.maker).getStatus()).isEqualTo(PeriodStatus.REOPENED);
    }

    @Test
    void reportsBalanceAndFilterByBranch() {
        f.post(today, "1130", "3100", "5000000", f.headOffice);
        f.post(today, "1210", "1130", "1000000", f.branch);
        f.post(today, "1130", "4100", "30000", f.branch);
        f.post(today, "5410", "1130", "12000", f.branch);

        TrialBalance tb = f.reports.trialBalance(today, null, f.maker);
        assertThat(tb.isBalanced()).isTrue();
        assertThat(tb.getTotalDebit()).isEqualByComparingTo(tb.getTotalCredit());

        FinancialStatement bs = f.reports.balanceSheet(today, null, f.maker);
        assertThat(bs.getTotals().get("totalAssets")).isEqualByComparingTo("5018000");
        assertThat(bs.getTotals().get("difference")).isEqualByComparingTo("0");
        assertThat(bs.getSections().get(2).getRows()).anySatisfy(r -> assertThat(r.getAmount()).isEqualByComparingTo("18000"));

        FinancialStatement branchPl = f.reports.incomeStatement(today.withDayOfMonth(1), today, f.branch, f.maker);
        assertThat(branchPl.getTotals().get("netProfit")).isEqualByComparingTo("18000");

        AccountStatement cash = f.reports.accountStatement("1130", today, today, null, f.maker);
        assertThat(cash.getOpeningBalance()).isEqualByComparingTo("0");
        assertThat(cash.getLines()).hasSize(4);
        assertThat(cash.getClosingBalance()).isEqualByComparingTo("4018000");
    }

    @Test
    void anotherInstitutionSeesNothing() {
        f.post(today, "1130", "3100", "1000", f.headOffice);
        var other = new tz.com.microfinace.auth.services.AuthContext(UUID.randomUUID(), UUID.randomUUID(), null, "ADMIN");
        UUID entryId = f.entries.keySet().iterator().next();

        assertThatThrownBy(() -> f.journals.getJournal(entryId, other)).isInstanceOf(AfriException.class).hasMessage("Journal not found");
        assertThatThrownBy(() -> f.chart.getAccount(f.account("1130").getId(), other)).hasMessage("Account not found");
    }

    private static ManualJournalRequest journal(LocalDate date, JournalLineRequest... lines) {
        return new ManualJournalRequest(date, "Test journal", null, null, List.of(lines));
    }

    private JournalLineRequest line(String code, String debit, String credit) {
        return new JournalLineRequest(code, f.headOffice, debit == null ? null : new BigDecimal(debit), credit == null ? null : new BigDecimal(credit),
                null, null, null);
    }

    @Test
    void oneLedgerGivesAnIfrsAndARegulatoryBookAndEachClosesItsOwnResult() {
        f.fiscalYearStartMonth = lastMonth.plusMonths(1).getMonthValue();
        f.post(lastMonth.atDay(3), "1130", "4100", "1000", f.branch);                        // in every book
        f.post(lastMonth.atDay(5), "5200", "1290", "300", f.branch, Book.IFRS);              // IFRS 9 ECL
        f.post(lastMonth.atDay(5), "5200", "1290", "200", f.branch, Book.REGULATORY);        // the regulator's provision

        BigDecimal ifrsProfit = f.reports.incomeStatement(lastMonth.atDay(1), lastMonth.atEndOfMonth(), null, Book.IFRS, f.maker).getTotals().get("netProfit");
        BigDecimal regulatoryProfit = f.reports.incomeStatement(lastMonth.atDay(1), lastMonth.atEndOfMonth(), null, Book.REGULATORY, f.maker)
                .getTotals().get("netProfit");
        assertThat(ifrsProfit).isEqualByComparingTo("700");
        assertThat(regulatoryProfit).isEqualByComparingTo("800");
        assertThat(f.reports.trialBalance(lastMonth.atEndOfMonth(), null, f.maker).getRows()).as("IFRS by default")
                .anySatisfy(r -> { assertThat(r.getAccountCode()).isEqualTo("1290"); assertThat(r.getCreditBalance()).isEqualByComparingTo("300"); });
        assertThat(f.reports.accountStatement("1290", lastMonth.atDay(1), lastMonth.atEndOfMonth(), null, Book.REGULATORY, f.maker).getClosingBalance())
                .isEqualByComparingTo("-200");

        f.periodsService.close(lastMonth.toString(), f.maker);

        for (Book book : Book.views()) {
            FinancialStatement bs = f.reports.balanceSheet(lastMonth.atEndOfMonth(), null, book, f.maker);
            assertThat(bs.getTotals().get("difference")).as(book + " balances").isEqualByComparingTo("0");
            assertThat(bs.getSections().get(2).getRows()).as(book + " result closed to retained earnings")
                    .singleElement().satisfies(r -> {
                        assertThat(r.getAccountCode()).isEqualTo("3200");
                        assertThat(r.getAmount()).isEqualByComparingTo(book == Book.REGULATORY ? "800" : "700"); // local GAAP follows IFRS by default
                    });
        }
        assertThat(f.entries.values()).filteredOn(e -> e.getSource() == JournalSource.YEAR_END).extracting(JournalEntry::getBook)
                .containsExactlyInAnyOrder(Book.ALL, Book.IFRS, Book.REGULATORY);
    }
}
