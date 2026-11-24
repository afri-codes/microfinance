package tz.com.microfinace.product.entities;

/** ACTIVE products can be sold (from their published version); RETIRED ones only serve existing accounts. */
public enum ProductStatus {
    ACTIVE, RETIRED
}
