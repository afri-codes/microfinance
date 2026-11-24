package tz.com.microfinace.riskScoring.services;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Which scorecard may score (BP-62 step 5, FR-CMP-06), answered by the modelGovernance package. Empty while the
 * institution's scorecard is not yet governed (the approved scorecard scores, as before).
 */
public interface ScorecardGovernance {
    /**
     * @param champion the scorecard version that decides (0 = the built-in one); null = no approved version, so
     *                 scoring is rule-based and every application goes to a person
     * @param shadows  scorecard versions scored alongside without deciding (shadow and challenger)
     */
    record Selection(Integer champion, List<Integer> shadows, String note) {
    }

    Optional<Selection> select(UUID tenantId);

    /** True once a scorecard model is registered: scorecard versions are then approved through the model registry. */
    boolean registered(UUID tenantId);
}
