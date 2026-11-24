package tz.com.microfinace.product.entities;

/** Recorded steps of a product's life (BP-05 control: every parameter change is audited with old and new values). */
public enum ProductChangeAction {
    CREATED, VERSION_CREATED, EDITED, SUBMITTED, REJECTED, PUBLISHED, RETIRED
}
