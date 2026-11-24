package tz.com.microfinace.notification.services;

import tz.com.microfinace.notification.entities.NotificationEvent;

import java.util.EnumMap;
import java.util.Map;

import static tz.com.microfinace.notification.entities.NotificationEvent.*;

/** Built-in SMS wording in English and Swahili, used until an institution activates its own. */
public final class DefaultTemplates {
    static final Map<NotificationEvent, String> EN = new EnumMap<>(NotificationEvent.class);
    static final Map<NotificationEvent, String> SW = new EnumMap<>(NotificationEvent.class);

    static {
        EN.put(SAVINGS_ACCOUNT_OPENED, "Dear {{name}}, your {{institution}} savings account {{accountNo}} is open.");
        EN.put(SAVINGS_DEPOSITED, "Dear {{name}}, {{currency}} {{amount}} deposited to account {{accountNo}}. Balance {{currency}} {{balance}}. {{institution}}");
        EN.put(SAVINGS_WITHDRAWN, "Dear {{name}}, {{currency}} {{amount}} withdrawn from account {{accountNo}}. Balance {{currency}} {{balance}}. {{institution}}");
        EN.put(ACCOUNT_DORMANT, "Dear {{name}}, account {{accountNo}} is dormant after no activity. Visit {{institution}} with your ID to reactivate it.");
        EN.put(COLLECTION_NOTICE_30, "Dear {{name}}, loan {{loanNo}} is {{daysOverdue}} days overdue: {{currency}} {{amountDue}}. Please pay now or call us to agree a plan. {{institution}}");
        EN.put(COLLECTION_NOTICE_60, "Dear {{name}}, loan {{loanNo}} is {{daysOverdue}} days overdue: {{currency}} {{amountDue}}. Your guarantors may be contacted. Please pay or visit your branch. {{institution}}");
        EN.put(COLLECTION_NOTICE_90, "Dear {{name}}, loan {{loanNo}} is {{daysOverdue}} days overdue: {{currency}} {{amountDue}}. We may use your savings or collateral as agreed in the contract. Please contact your branch now. {{institution}}");
        EN.put(LOAN_DECLINED, "Dear {{name}}, we cannot offer loan {{applicationNo}} at this time. Main reasons: {{reasons}}. You may ask for a person to review this decision at your branch. {{institution}}");
        EN.put(LOAN_APPROVED, "Dear {{name}}, your loan application {{applicationNo}} for {{currency}} {{amount}} is approved. {{institution}}");
        EN.put(LOAN_OFFER_ISSUED, "Dear {{name}}, your loan offer {{applicationNo}}: {{currency}} {{amount}}, total to repay {{currency}} {{totalPayable}} in {{instalments}} instalments of {{currency}} {{instalmentAmount}} (APR {{apr}}%). Sign by {{expiresOn}}. {{institution}}");
        EN.put(PROMOTION, "{{message}} {{institution}}");
        EN.put(TOP_UP_OFFER, "Dear {{name}}, thank you for repaying loan {{loanNo}} well. You can top it up to {{currency}} {{maxAmount}} until {{expiresOn}}; visit your branch or call your loan officer. To stop offers, tell your branch. {{institution}}");
        EN.put(CLIENT_SURVEY, "Dear {{name}}, how has your business done since loan cycle {{cycle}}? Please answer 4 short questions in the {{institution}} app or USSD menu, or tell your loan officer. Your answers help us serve you better.");
        EN.put(CREDIT_LINE_STATEMENT, "Dear {{name}}, credit line {{lineNo}}: balance {{currency}} {{balance}}. Minimum payment {{currency}} {{minimumDue}} by {{dueOn}}; paying more saves interest. {{institution}}");
        EN.put(BALANCE_REPLY, "Dear {{name}}, {{balances}}. {{institution}}");
        EN.put(PREFERENCE_CONFIRMED, "Dear {{name}}, {{change}}. {{institution}}");
        EN.put(LOAN_DISBURSED, "Dear {{name}}, loan {{loanNo}} of {{currency}} {{amount}} is paid out. First instalment {{currency}} {{nextDueAmount}} due {{nextDueDate}}. {{institution}}");
        EN.put(REPAYMENT_POSTED, "Dear {{name}}, payment of {{currency}} {{amount}} received for loan {{loanNo}}. Balance {{currency}} {{outstanding}}. {{institution}}");
        EN.put(LOAN_CLOSED, "Dear {{name}}, loan {{loanNo}} is fully paid. Thank you for banking with {{institution}}.");
        EN.put(REPAYMENT_DUE, "Dear {{name}}, reminder: {{currency}} {{amountDue}} for loan {{loanNo}} is due on {{dueDate}}. {{institution}}");
        EN.put(LOAN_OVERDUE, "Dear {{name}}, {{currency}} {{amountDue}} for loan {{loanNo}} due {{dueDate}} is {{daysOverdue}} days overdue. Please pay to avoid penalties. {{institution}}");

        SW.put(SAVINGS_ACCOUNT_OPENED, "Ndugu {{name}}, akaunti yako ya akiba {{accountNo}} ya {{institution}} imefunguliwa.");
        SW.put(SAVINGS_DEPOSITED, "Ndugu {{name}}, {{currency}} {{amount}} zimewekwa kwenye akaunti {{accountNo}}. Salio {{currency}} {{balance}}. {{institution}}");
        SW.put(SAVINGS_WITHDRAWN, "Ndugu {{name}}, {{currency}} {{amount}} zimetolewa kwenye akaunti {{accountNo}}. Salio {{currency}} {{balance}}. {{institution}}");
        SW.put(ACCOUNT_DORMANT, "Ndugu {{name}}, akaunti {{accountNo}} imesimama kwa kukosa miamala. Tembelea {{institution}} na kitambulisho kuiwasha.");
        SW.put(COLLECTION_NOTICE_30, "Ndugu {{name}}, mkopo {{loanNo}} umechelewa siku {{daysOverdue}}: {{currency}} {{amountDue}}. Tafadhali lipa sasa au tupigie tukubaliane mpango. {{institution}}");
        SW.put(COLLECTION_NOTICE_60, "Ndugu {{name}}, mkopo {{loanNo}} umechelewa siku {{daysOverdue}}: {{currency}} {{amountDue}}. Wadhamini wako wanaweza kuwasiliana nao. Tafadhali lipa au fika tawini. {{institution}}");
        SW.put(COLLECTION_NOTICE_90, "Ndugu {{name}}, mkopo {{loanNo}} umechelewa siku {{daysOverdue}}: {{currency}} {{amountDue}}. Tunaweza kutumia akiba au dhamana yako kama ilivyo kwenye mkataba. Tafadhali wasiliana na tawi lako sasa. {{institution}}");
        SW.put(LOAN_DECLINED, "Ndugu {{name}}, hatuwezi kukupa mkopo {{applicationNo}} kwa sasa. Sababu kuu: {{reasons}}. Unaweza kuomba mtu apitie uamuzi huu katika tawi lako. {{institution}}");
        SW.put(LOAN_APPROVED, "Ndugu {{name}}, ombi lako la mkopo {{applicationNo}} la {{currency}} {{amount}} limeidhinishwa. {{institution}}");
        SW.put(LOAN_OFFER_ISSUED, "Ndugu {{name}}, ofa ya mkopo {{applicationNo}}: {{currency}} {{amount}}, jumla ya kulipa {{currency}} {{totalPayable}} kwa marejesho {{instalments}} ya {{currency}} {{instalmentAmount}} (APR {{apr}}%). Saini kabla ya {{expiresOn}}. {{institution}}");
        SW.put(PROMOTION, "{{message}} {{institution}}");
        SW.put(TOP_UP_OFFER, "Ndugu {{name}}, asante kwa kulipa vizuri mkopo {{loanNo}}. Unaweza kuongeza mkopo hadi {{currency}} {{maxAmount}} kabla ya {{expiresOn}}; tembelea tawi au mpigie afisa wako. Kusitisha ofa, mjulishe tawi lako. {{institution}}");
        SW.put(CLIENT_SURVEY, "Ndugu {{name}}, biashara yako imeendeleaje tangu mzunguko wa mkopo {{cycle}}? Tafadhali jibu maswali 4 mafupi kwenye programu au menyu ya USSD ya {{institution}}, au mweleze afisa wako. Majibu yako yanatusaidia kukuhudumia vizuri zaidi.");
        SW.put(CREDIT_LINE_STATEMENT, "Ndugu {{name}}, mkopo wa mzunguko {{lineNo}}: salio {{currency}} {{balance}}. Malipo ya chini {{currency}} {{minimumDue}} kabla ya {{dueOn}}; ukilipa zaidi unaokoa riba. {{institution}}");
        SW.put(BALANCE_REPLY, "Ndugu {{name}}, {{balances}}. {{institution}}");
        SW.put(PREFERENCE_CONFIRMED, "Ndugu {{name}}, {{change}}. {{institution}}");
        SW.put(LOAN_DISBURSED, "Ndugu {{name}}, mkopo {{loanNo}} wa {{currency}} {{amount}} umetolewa. Rejesho la kwanza {{currency}} {{nextDueAmount}} tarehe {{nextDueDate}}. {{institution}}");
        SW.put(REPAYMENT_POSTED, "Ndugu {{name}}, malipo ya {{currency}} {{amount}} ya mkopo {{loanNo}} yamepokelewa. Salio {{currency}} {{outstanding}}. {{institution}}");
        SW.put(LOAN_CLOSED, "Ndugu {{name}}, mkopo {{loanNo}} umelipwa wote. Asante kwa kuchagua {{institution}}.");
        SW.put(REPAYMENT_DUE, "Ndugu {{name}}, kumbusho: {{currency}} {{amountDue}} ya mkopo {{loanNo}} inatakiwa tarehe {{dueDate}}. {{institution}}");
        SW.put(LOAN_OVERDUE, "Ndugu {{name}}, {{currency}} {{amountDue}} ya mkopo {{loanNo}} iliyotakiwa {{dueDate}} imechelewa siku {{daysOverdue}}. Tafadhali lipa kuepuka adhabu. {{institution}}");
    }

    static String body(NotificationEvent event, String language) {
        return ("sw".equals(language) ? SW : EN).get(event);
    }

    static boolean hasLanguage(String language) {
        return "en".equals(language) || "sw".equals(language);
    }

    private DefaultTemplates() {
    }

    /** Whether the built-in wording exists for the event in the language (en, sw): for the translation coverage review. */
    public static boolean has(NotificationEvent event, String language) {
        return ("sw".equals(language) ? SW : "en".equals(language) ? EN : Map.<NotificationEvent, String>of()).containsKey(event);
    }
}
