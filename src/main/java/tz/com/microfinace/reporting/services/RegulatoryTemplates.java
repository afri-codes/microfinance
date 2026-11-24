package tz.com.microfinace.reporting.services;

import java.util.List;
import java.util.Map;

/**
 * Country report templates (BP-40, BP-79 country pack): which returns an institution owes, how often, by when, and the
 * sections each holds. Deadlines are defaults to confirm against the regulator's current circulars; the institution
 * sets its own on each obligation.
 */
public final class RegulatoryTemplates {
    public enum Frequency { MONTHLY, QUARTERLY, ANNUAL }

    public enum Section {
        PORTFOLIO_QUALITY("Loan portfolio and arrears"), PROVISIONING("Loan classification and provisioning"), LARGE_EXPOSURES("Large exposures"),
        INSIDER_LOANS("Loans to insiders"), CAPITAL_ADEQUACY("Capital adequacy (placeholder weights)"), LIQUIDITY("Liquidity"), DEPOSITS("Deposits"),
        INTEREST_RATES("Interest rate and fee disclosures"), KYC_COMPLETENESS("KYC completeness"), AML_STATISTICS("AML statistics");

        public final String title;

        Section(String title) {
            this.title = title;
        }
    }

    public record Template(String code, String name, Frequency frequency, int dueDays, List<Section> sections) {
    }

    private static final List<Section> PORTFOLIO = List.of(Section.PORTFOLIO_QUALITY, Section.PROVISIONING, Section.LARGE_EXPOSURES, Section.INSIDER_LOANS);
    private static final List<Section> PRUDENTIAL = List.of(Section.CAPITAL_ADEQUACY, Section.LIQUIDITY, Section.DEPOSITS, Section.INTEREST_RATES);
    private static final List<Section> COMPLIANCE = List.of(Section.KYC_COMPLETENESS, Section.AML_STATISTICS);

    static final Map<String, List<Template>> BY_COUNTRY = Map.of(
            "TZ", List.of(new Template("TZ_MONTHLY_PORTFOLIO", "Monthly loan portfolio, classification and provisioning return", Frequency.MONTHLY, 10, PORTFOLIO),
                    new Template("TZ_QUARTERLY_PRUDENTIAL", "Quarterly prudential return: capital, liquidity, deposits, interest rates", Frequency.QUARTERLY, 30, PRUDENTIAL),
                    new Template("TZ_QUARTERLY_COMPLIANCE", "Quarterly KYC and AML statistics", Frequency.QUARTERLY, 30, COMPLIANCE)),
            "KE", List.of(new Template("KE_MONTHLY_PORTFOLIO", "Monthly risk classification of assets and provisioning", Frequency.MONTHLY, 15, PORTFOLIO),
                    new Template("KE_QUARTERLY_PRUDENTIAL", "Quarterly capital adequacy, liquidity and deposits return", Frequency.QUARTERLY, 30, PRUDENTIAL),
                    new Template("KE_QUARTERLY_COMPLIANCE", "Quarterly KYC and AML statistics", Frequency.QUARTERLY, 30, COMPLIANCE)));

    static final List<Template> GENERIC = List.of(new Template("GENERIC_MONTHLY_PORTFOLIO", "Monthly portfolio and provisioning return", Frequency.MONTHLY, 15, PORTFOLIO),
            new Template("GENERIC_QUARTERLY_PRUDENTIAL", "Quarterly prudential return", Frequency.QUARTERLY, 30, PRUDENTIAL),
            new Template("GENERIC_QUARTERLY_COMPLIANCE", "Quarterly KYC and AML statistics", Frequency.QUARTERLY, 30, COMPLIANCE));

    private RegulatoryTemplates() {
    }

    public static List<Template> forCountry(String country) {
        return BY_COUNTRY.getOrDefault(country == null ? "" : country, GENERIC);
    }

    public static Template find(String code) {
        return java.util.stream.Stream.concat(BY_COUNTRY.values().stream().flatMap(List::stream), GENERIC.stream()).filter(t -> t.code().equals(code)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No template " + code));
    }
}
