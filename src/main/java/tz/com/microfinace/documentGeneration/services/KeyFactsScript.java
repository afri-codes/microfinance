package tz.com.microfinace.documentGeneration.services;

import tz.com.microfinace.documentGeneration.dto.KeyFacts;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * The key facts in short spoken sentences (BP-64 step 4), in English or Swahili: what the officer reads aloud, what an
 * audio recording says, and what the SMS summary carries. Same order for every product: what you receive, what it
 * costs, how you repay, what happens if you are late, your rights.
 */
public final class KeyFactsScript {
    private KeyFactsScript() {
    }

    public static String spoken(KeyFacts k, String complaintsPhone) {
        boolean sw = "sw".equals(k.language());
        String c = k.currency() + " ";
        StringBuilder s = new StringBuilder();
        if (sw) {
            if (k.murabaha()) { // BP-67: a sale, not a loan
                s.append("Huu ni muhtasari wa ununuzi wako wa Murabaha kutoka ").append(k.lender()).append(". ");
                s.append(k.lender()).append(" inanunua mali na kukuuzia kwa gharama yake ya ").append(c).append(money(k.amount()))
                        .append(" pamoja na faida ya ").append(c).append(money(k.totalInterest())).append(", iliyowekwa sasa na haitaongezeka. Hakuna riba. ");
            } else {
                s.append("Huu ni muhtasari wa mkopo wako kutoka ").append(k.lender()).append(". ");
                s.append("Unakopa ").append(c).append(money(k.amount())).append(". Utapokea ").append(c).append(money(k.netReceived())).append(". ");
                s.append("Gharama yote ya mkopo, ").append(k.islamicContract() == null ? "riba" : "faida").append(" na ada, ni ")
                        .append(c).append(money(k.totalInterest().add(k.totalFees()))).append(". ");
            }
            if (k.apr() != null) s.append("Gharama kwa mwaka (APR) ni asilimia ").append(pct(k.apr())).append(". ");
            s.append("Utalipa jumla ya ").append(c).append(money(k.totalPayable())).append(", kwa marejesho ").append(k.instalments()).append(" ")
                    .append(k.frequency().toLowerCase()).append(" ya ").append(c).append(money(k.instalmentAmount())).append(". ");
            s.append("Rejesho la kwanza ni tarehe ").append(k.firstDueDate()).append(" na la mwisho ni tarehe ").append(k.lastDueDate()).append(". ");
            if (!k.penalties().isEmpty()) s.append("Ukichelewa kulipa: ").append(String.join("; ", k.penalties())).append(". ");
            s.append(k.earlyRepayment()).append(". ");
            if (k.refinanceNote() != null) s.append(k.refinanceNote()).append(" ");
            if (k.coolingOff() != null) s.append(k.coolingOff()).append(" ");
            s.append("Una haki ya kuuliza swali lolote kabla ya kusaini. Malalamiko: piga ").append(complaintsPhone).append(". ");
            s.append("Ofa hii inaisha tarehe ").append(k.expiresOn()).append(".");
        } else {
            if (k.murabaha()) { // BP-67: a sale, not a loan
                s.append("This is a summary of your Murabaha purchase from ").append(k.lender()).append(". ");
                s.append(k.lender()).append(" buys the asset and sells it to you at its cost of ").append(c).append(money(k.amount()))
                        .append(" plus a profit of ").append(c).append(money(k.totalInterest())).append(", fixed now and never increased. No interest is charged. ");
            } else {
                s.append("This is a summary of your loan from ").append(k.lender()).append(". ");
                s.append("You borrow ").append(c).append(money(k.amount())).append(". You receive ").append(c).append(money(k.netReceived())).append(". ");
                s.append("The loan costs ").append(c).append(money(k.totalInterest().add(k.totalFees())))
                        .append(k.islamicContract() == null ? " in interest and fees. " : " in profit and fees. ");
            }
            if (k.apr() != null) s.append("The annual cost (APR) is ").append(pct(k.apr())).append(" percent. ");
            s.append("You repay ").append(c).append(money(k.totalPayable())).append(" in all, in ").append(k.instalments()).append(" ")
                    .append(k.frequency().toLowerCase()).append(" instalments of ").append(c).append(money(k.instalmentAmount())).append(". ");
            s.append("The first is due on ").append(k.firstDueDate()).append(" and the last on ").append(k.lastDueDate()).append(". ");
            if (!k.penalties().isEmpty()) s.append("If you pay late: ").append(String.join("; ", k.penalties())).append(". ");
            s.append(k.earlyRepayment()).append(". ");
            if (k.refinanceNote() != null) s.append(k.refinanceNote()).append(" ");
            if (k.coolingOff() != null) s.append(k.coolingOff()).append(" ");
            s.append("You may ask any question before signing. Complaints: call ").append(complaintsPhone).append(". ");
            s.append("This offer ends on ").append(k.expiresOn()).append(".");
        }
        return s.toString();
    }

    /** The SMS summary (one message of the key figures; the statement itself stays the reference). */
    public static String sms(KeyFacts k) {
        boolean sw = "sw".equals(k.language());
        String c = k.currency() + " ";
        return sw
                ? k.lender() + ": ofa " + k.offerNo() + (k.murabaha() ? ". Murabaha: gharama " + c + money(k.amount()) + ", faida " + c + money(k.totalInterest()) + ", bei ya mauzo "
                : ". Mkopo " + c + money(k.amount()) + ", unapokea " + c + money(k.netReceived()) + ", jumla ya kulipa ")
                + c + money(k.totalPayable()) + " kwa marejesho " + k.instalments() + " ya " + c + money(k.instalmentAmount())
                + (k.apr() == null ? "" : ", APR " + pct(k.apr()) + "%") + ". Uliza swali lolote kabla ya kusaini."
                : k.lender() + ": offer " + k.offerNo() + (k.murabaha() ? ". Murabaha: cost " + c + money(k.amount()) + ", profit " + c + money(k.totalInterest()) + ", sale price "
                : ". Loan " + c + money(k.amount()) + ", you receive " + c + money(k.netReceived()) + ", total to repay ")
                + c + money(k.totalPayable()) + " in " + k.instalments() + " instalments of " + c + money(k.instalmentAmount())
                + (k.apr() == null ? "" : ", APR " + pct(k.apr()) + "%") + ". Ask any question before you sign.";
    }

    private static String money(BigDecimal v) {
        return v == null ? "0" : String.format("%,.0f", v.setScale(0, RoundingMode.HALF_UP));
    }

    private static String pct(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }
}
