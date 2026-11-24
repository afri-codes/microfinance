package tz.com.microfinace.product.entities;

/** Version lifecycle (BP-05): DRAFT is edited by the product manager, IN_REVIEW waits for a different approver,
 * PUBLISHED is immutable and sold from its effective date, INACTIVE is a version of a retired product that never went live. */
public enum VersionStatus {
    DRAFT, IN_REVIEW, PUBLISHED, INACTIVE
}
