package tz.com.microfinace.compliance.services;

import tz.com.microfinace.compliance.entities.AmlAlert;
import tz.com.microfinace.customer.dto.CustomerKycView;

import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A suspicious transaction report in goAML XML (FR-CMP-02), the FIU format used by the Tanzania and Kenya FIUs and
 * most of their peers: the reporting entity, the reason and action, each transaction with our customer on the from or to side, and
 * the scenario codes as report indicators. Element names follow the goAML 4.0 report schema; check the file against
 * the FIU's current XSD before the first live submission.
 */
public final class GoAmlWriter {
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private GoAmlWriter() {
    }

    public record Report(String entityId, String reportNo, String caseNo, LocalDateTime submittedOn, String baseCurrency, String country, String reason,
                         String actionTaken, String reportingPerson, CustomerKycView customer, List<AmlAlert> transactions) {
    }

    public static String write(Report r) {
        StringBuilder x = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<report>\n");
        el(x, 1, "rentity_id", r.entityId() == null ? "" : r.entityId());
        el(x, 1, "submission_code", "E");
        el(x, 1, "report_code", "STR");
        el(x, 1, "entity_reference", r.reportNo() + "/" + r.caseNo());
        el(x, 1, "submission_date", TS.format(r.submittedOn()));
        el(x, 1, "currency_code_local", r.baseCurrency());
        x.append("  <reporting_person>\n");
        el(x, 2, "last_name", r.reportingPerson());
        x.append("  </reporting_person>\n");
        el(x, 1, "reason", r.reason());
        el(x, 1, "action", r.actionTaken() == null ? "" : r.actionTaken());
        Set<String> indicators = new LinkedHashSet<>();
        for (AmlAlert t : r.transactions()) {
            x.append("  <transaction>\n");
            el(x, 2, "transactionnumber", t.getAlertNo());
            el(x, 2, "internal_ref_number", t.getTransactionRef());
            el(x, 2, "transaction_description", t.getTransactionType() + (t.getAccountRef() == null ? "" : " " + t.getAccountRef()));
            el(x, 2, "date_transaction", TS.format(t.getCreatedAt() == null ? r.submittedOn() : t.getCreatedAt()));
            el(x, 2, "transmode_code", transmode(t.getChannel()));
            el(x, 2, "amount_local", t.getAmountBase().setScale(2, RoundingMode.HALF_UP).toPlainString());
            String side = t.isOutbound() ? "t_from_my_client" : "t_to_my_client";
            x.append("    <").append(side).append(">\n");
            el(x, 3, t.isOutbound() ? "from_funds_code" : "to_funds_code", funds(t.getChannel()));
            if (!t.getCurrency().equals(r.baseCurrency())) {
                x.append("      <").append(t.isOutbound() ? "from_foreign_currency" : "to_foreign_currency").append(">\n");
                el(x, 4, "foreign_currency_code", t.getCurrency());
                el(x, 4, "foreign_amount", t.getAmount().setScale(2, RoundingMode.HALF_UP).toPlainString());
                x.append("      </").append(t.isOutbound() ? "from_foreign_currency" : "to_foreign_currency").append(">\n");
            }
            person(x, t.isOutbound() ? "from_person" : "to_person", r.customer(), r.country());
            el(x, 3, t.isOutbound() ? "from_country" : "to_country", r.country());
            x.append("    </").append(side).append(">\n");
            if (t.getCounterpartyName() != null) {
                String other = t.isOutbound() ? "t_to" : "t_from";
                x.append("    <").append(other).append(">\n");
                el(x, 3, t.isOutbound() ? "to_funds_code" : "from_funds_code", funds(t.getChannel()));
                x.append("      <").append(t.isOutbound() ? "to_person" : "from_person").append(">\n");
                el(x, 4, "last_name", t.getCounterpartyName());
                x.append("      </").append(t.isOutbound() ? "to_person" : "from_person").append(">\n");
                x.append("    </").append(other).append(">\n");
            }
            x.append("  </transaction>\n");
            indicators.addAll(List.of(t.getScenarioCodes().split(",")));
        }
        x.append("  <report_indicators>\n");
        for (String i : indicators) if (!i.isBlank()) el(x, 2, "indicator", i);
        x.append("  </report_indicators>\n</report>\n");
        return x.toString();
    }

    private static void person(StringBuilder x, String tag, CustomerKycView c, String country) {
        x.append("      <").append(tag).append(">\n");
        if (c.firstName() != null) el(x, 4, "first_name", c.firstName());
        if (c.middleName() != null) el(x, 4, "middle_name", c.middleName());
        el(x, 4, "last_name", c.lastName() != null ? c.lastName() : c.businessName() != null ? c.businessName() : c.displayName());
        if (c.dateOfBirth() != null) el(x, 4, "birthdate", c.dateOfBirth() + "T00:00:00");
        if (c.idNumber() != null) {
            x.append("        <identification>\n");
            el(x, 5, "type", c.idType() == null ? "OTHER" : c.idType().name());
            el(x, 5, "number", c.idNumber());
            el(x, 5, "issue_country", country);
            x.append("        </identification>\n");
        }
        if (c.phone() != null) {
            x.append("        <phones>\n          <phone>\n");
            el(x, 6, "tph_contact_type", "PRIVATE");
            el(x, 6, "tph_communication_type", "MOBILE");
            el(x, 6, "tph_number", c.phone());
            x.append("          </phone>\n        </phones>\n");
        }
        x.append("      </").append(tag).append(">\n");
    }

    private static String transmode(String channel) {
        return switch (channel) {
            case "CASH" -> "CASH";
            case "MOBILE_MONEY" -> "MOBILE";
            case "BANK" -> "EFT";
            default -> "OTHER";
        };
    }

    private static String funds(String channel) {
        return "CASH".equals(channel) ? "CASH" : "DEPOSIT";
    }

    private static void el(StringBuilder x, int depth, String name, String value) {
        x.append("  ".repeat(depth)).append('<').append(name).append('>').append(escape(value)).append("</").append(name).append(">\n");
    }

    static String escape(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '&' -> out.append("&amp;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&apos;");
                default -> { if (ch >= 0x20 || ch == '\n' || ch == '\t') out.append(ch); }
            }
        }
        return out.toString();
    }
}
