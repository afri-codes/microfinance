package tz.com.microfinace.opsGovernance.services;

import tz.com.microfinace.opsGovernance.entities.RegulatoryReport;

import java.time.LocalDateTime;

/**
 * The regulator's incident-report format and deadlines (BP-74 step 4). Hours from classification as major for the
 * initial report, from the initial one for the intermediate, days from resolution for the final. Values are the
 * common published ones; each tenant's compliance officer confirms them against the current rule.
 */
public enum RegulatorTemplate {
    /** Bank of Tanzania cyber and ICT incident reporting. */
    BOT_TZ("Bank of Tanzania ICT incident report", 24, 72, 30),
    /** EU DORA Art. 19 major ICT-related incident reporting. */
    DORA_EU("DORA major ICT-related incident report", 4, 72, 30),
    GENERIC("ICT incident report", 24, 72, 30);

    private final String title;
    private final int initialHours, intermediateHours, finalDays;

    RegulatorTemplate(String title, int initialHours, int intermediateHours, int finalDays) {
        this.title = title;
        this.initialHours = initialHours;
        this.intermediateHours = intermediateHours;
        this.finalDays = finalDays;
    }

    public String title() {
        return title;
    }

    public static RegulatorTemplate forCountry(String countryCode) {
        if ("TZ".equalsIgnoreCase(countryCode)) return BOT_TZ;
        if (countryCode != null && java.util.Set.of("AT", "BE", "BG", "HR", "CY", "CZ", "DK", "EE", "FI", "FR", "DE", "GR", "HU", "IE", "IT", "LV", "LT",
                "LU", "MT", "NL", "PL", "PT", "RO", "SK", "SI", "ES", "SE").contains(countryCode.toUpperCase())) return DORA_EU;
        return GENERIC;
    }

    public LocalDateTime deadline(RegulatoryReport.Stage stage, LocalDateTime detected, LocalDateTime classified, LocalDateTime resolved) {
        LocalDateTime initial = classified.plusHours(initialHours);
        if (this == DORA_EU && initial.isAfter(detected.plusHours(24))) initial = detected.plusHours(24); // and within 24 hours of detection
        return switch (stage) {
            case INITIAL -> initial;
            case INTERMEDIATE -> initial.plusHours(intermediateHours);
            case FINAL -> (resolved != null ? resolved : LocalDateTime.now()).plusDays(finalDays);
        };
    }
}
