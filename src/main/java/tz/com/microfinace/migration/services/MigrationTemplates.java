package tz.com.microfinace.migration.services;

import tz.com.microfinace.migration.entities.MigrationKind;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The upload templates (FR-TEN-14): columns of each file, which are required, and an example row. Dates are
 * yyyy-MM-dd, amounts plain numbers in the institution's base currency, branches by org-unit code, officers by email.
 * customer_ref is a legacy_ref of this batch's customer file, or the number of a customer already on the platform.
 */
public final class MigrationTemplates {
    public record Column(String name, boolean required, String example, String help) {
    }

    private static final Map<MigrationKind, List<Column>> COLUMNS = new LinkedHashMap<>();

    static {
        COLUMNS.put(MigrationKind.CUSTOMER, List.of(
                c("legacy_ref", true, "M-00123", "the member number in the legacy system; unique in the file"),
                c("type", true, "INDIVIDUAL", "INDIVIDUAL (needs first_name, last_name, gender, date_of_birth, id_type, id_number, phone) or BUSINESS (business_name, id_number, phone)"),
                c("first_name", false, "Asha", "individuals"), c("middle_name", false, "", ""), c("last_name", false, "Juma", "individuals"),
                c("business_name", false, "", "businesses"), c("tin", false, "", "businesses"),
                c("gender", false, "FEMALE", "FEMALE, MALE or OTHER"), c("date_of_birth", false, "1988-04-12", ""),
                c("id_type", false, "NATIONAL_ID", "NATIONAL_ID, PASSPORT, VOTER_ID, DRIVING_LICENCE or BUSINESS_REGISTRATION"),
                c("id_number", false, "19880412-12345-00001-27", ""), c("phone", false, "+255754111222", ""), c("email", false, "", ""),
                c("preferred_language", false, "sw", "en or sw"),
                c("branch_code", true, "MWZ", "the customer's branch"), c("officer_email", false, "juma@ziwa.example", "relationship officer"),
                c("kyc_tier", true, "BASIC", "KYC completed before cut-over: BASIC, STANDARD or ENHANCED"),
                c("risk_level", false, "LOW", "LOW (default), MEDIUM or HIGH"), c("pep", false, "no", "yes or no"),
                c("kyc_next_review", false, "", "default: a year after cut-over"),
                c("duplicate_justification", false, "", "why a shared phone or email is not a duplicate")));
        COLUMNS.put(MigrationKind.SAVINGS_ACCOUNT, List.of(
                c("legacy_ref", true, "SV-00123", "the account number in the legacy system"),
                c("customer_ref", true, "M-00123", ""), c("product_code", true, "AKIBA", "a published savings product"),
                c("branch_code", false, "", "default: the customer's branch"),
                c("balance", true, "250000.00", "ledger balance at the end of the cut-over date"),
                c("accrued_interest", false, "1250.00", "interest earned, not yet credited"),
                c("opened_on", true, "2021-03-01", ""), c("term_months", false, "", "fixed deposits and locked savings"),
                c("maturity_date", false, "", "default: opened_on plus term_months"), c("dormant", false, "no", "yes or no"),
                c("last_activity_on", false, "2026-10-30", "last customer transaction")));
        COLUMNS.put(MigrationKind.LOAN, List.of(
                c("legacy_ref", true, "LN-L-0456", "the loan number in the legacy system"),
                c("customer_ref", true, "M-00123", ""), c("product_code", true, "BIASHARA", "a published loan product"),
                c("branch_code", false, "", "default: the customer's branch"), c("officer_email", false, "", "default: the customer's officer"),
                c("principal", true, "1000000.00", "amount disbursed"), c("rate", true, "24", "nominal annual rate, percent"),
                c("tenure", true, "12", "number of instalments"), c("frequency", true, "MONTHLY", "the repayment frequency"),
                c("disbursed_on", true, "2026-06-15", "")));
        COLUMNS.put(MigrationKind.LOAN_SCHEDULE, List.of(
                c("loan_ref", true, "LN-L-0456", "legacy_ref of the loan"), c("number", true, "1", "1 to the number of instalments"),
                c("due_date", true, "2026-07-15", ""), c("principal_due", true, "83333.33", ""), c("interest_due", true, "20000.00", ""),
                c("fee_due", false, "0", ""), c("penalty_due", false, "0", "penalties charged so far"),
                c("principal_paid", false, "83333.33", "paid up to the cut-over date"), c("interest_paid", false, "20000.00", ""),
                c("fee_paid", false, "0", ""), c("penalty_paid", false, "0", "")));
        COLUMNS.put(MigrationKind.GL_BALANCE, List.of(
                c("account_code", true, "1110", "a posting account of the platform's chart"),
                c("branch_code", true, "MWZ", "the branch (or head office) the balance belongs to"),
                c("debit", false, "5000000.00", "the legacy trial balance at the end of the cut-over date: one of debit or credit"),
                c("credit", false, "", "")));
    }

    private MigrationTemplates() {
    }

    public static List<Column> columns(MigrationKind kind) {
        return COLUMNS.get(kind);
    }

    /** Header line and one example line. */
    public static String csv(MigrationKind kind) {
        List<Column> cols = columns(kind);
        return String.join(",", cols.stream().map(Column::name).toList()) + "\r\n"
                + String.join(",", cols.stream().map(c -> MigrationCsv.quote(c.example())).toList()) + "\r\n";
    }

    private static Column c(String name, boolean required, String example, String help) {
        return new Column(name, required, example, help);
    }
}
