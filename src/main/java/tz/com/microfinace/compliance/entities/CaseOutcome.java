package tz.com.microfinace.compliance.entities;

/** How a case ends (BP-38 step 7): enhanced monitoring adds to the score; STR and exit raise the customer's risk to HIGH. */
public enum CaseOutcome {
    NO_SUSPICION, ENHANCED_MONITORING, STR_FILED, EXIT_RELATIONSHIP
}
