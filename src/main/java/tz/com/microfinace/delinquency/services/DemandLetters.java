package tz.com.microfinace.delinquency.services;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/**
 * Demand letters 1, 2 and final (BP-28 step 8) in English or Swahili. Firm but fair (client protection principles): the
 * amount, what happens next, and how to reach the institution; no threats beyond what the contract allows.
 */
final class DemandLetters {
    private DemandLetters() {
    }

    static String text(int n, boolean sw, String name, String loanNo, String currency, BigDecimal overdue, int dpd, LocalDate today, String institution) {
        String amount = currency + " " + String.format("%,.0f", overdue.setScale(0, RoundingMode.HALF_UP));
        LocalDate by = today.plusDays(n == 3 ? 7 : 14);
        if (sw) {
            String title = n == 1 ? "BARUA YA KWANZA YA KUDAI" : n == 2 ? "BARUA YA PILI YA KUDAI" : "BARUA YA MWISHO YA KUDAI";
            String next = n == 1 ? "Tafadhali lipa au fika tawini ili tukubaliane mpango wa malipo."
                    : n == 2 ? "Usipolipa, tutawasiliana na wadhamini wako na tunaweza kutumia akiba iliyowekwa dhamana, kama mkataba unavyoruhusu."
                    : "Hii ni barua ya mwisho. Usipolipa, tutachukua hatua zilizo kwenye mkataba, ikiwemo dhamana na wadhamini, na tunaweza kuripoti kwa taasisi ya taarifa za mikopo.";
            return title + "\n" + today + "\n\nNdugu " + name + ",\n\nMkopo wako " + loanNo + " umechelewa siku " + dpd + ". Kiasi kilichochelewa ni " + amount
                    + ". Tafadhali lipa kufikia " + by + ".\n" + next + "\nKama una swali au malalamiko, wasiliana nasi.\n\n" + institution;
        }
        String title = n == 1 ? "FIRST DEMAND LETTER" : n == 2 ? "SECOND DEMAND LETTER" : "FINAL DEMAND LETTER";
        String next = n == 1 ? "Please pay, or visit your branch to agree a repayment plan."
                : n == 2 ? "If it is not paid, we will contact your guarantors and may use savings pledged as security, as the contract allows."
                : "This is the final demand. If it is not paid, we will take the steps the contract provides, including security and guarantors, and may report to the credit bureau.";
        return title + "\n" + today + "\n\nDear " + name + ",\n\nYour loan " + loanNo + " is " + dpd + " days overdue. The overdue amount is " + amount
                + ". Please pay by " + by + ".\n" + next + "\nIf you have a question or a complaint, please contact us.\n\n" + institution;
    }
}
