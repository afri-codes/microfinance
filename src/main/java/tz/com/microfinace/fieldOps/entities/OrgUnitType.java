package tz.com.microfinace.fieldOps.entities;

import java.util.EnumSet;
import java.util.Set;

/**
 * Levels of the institution's hierarchy (FR-TEN-11). Each node can be a GL cost-centre segment. The head office is
 * the root; regions group branches; service centres and village centres hang under a branch.
 */
public enum OrgUnitType {
    HEAD_OFFICE, REGION, BRANCH, SERVICE_CENTRE, CENTRE;

    /** Types this type may be placed under. */
    public Set<OrgUnitType> allowedParents() {
        return switch (this) {
            case HEAD_OFFICE -> EnumSet.noneOf(OrgUnitType.class);
            case REGION -> EnumSet.of(HEAD_OFFICE, REGION);
            case BRANCH -> EnumSet.of(HEAD_OFFICE, REGION);
            case SERVICE_CENTRE -> EnumSet.of(BRANCH);
            case CENTRE -> EnumSet.of(BRANCH, SERVICE_CENTRE);
        };
    }

    /** Units where customers and staff can be placed and business is done. */
    public boolean isOperating() {
        return this == BRANCH || this == SERVICE_CENTRE;
    }
}
