package tz.com.microfinace.product.entities;

/**
 * Islamic contract a financing product is sold under (FR-PRD-09, BP-67). Murabaha, Ijara (lease ending in ownership),
 * diminishing Musharakah and Qard Hasan run on the lending engine with their own accounts: the institution buys the asset
 * (alone, or its share) through the contract steps, the customer pays fixed rentals or units plus rent, and ownership
 * passes at the end. Mudarabah shares actual profit and loss, so it is not a schedule: it runs in the Mudarabah module.
 */
public enum IslamicContractType {
    /** Cost-plus sale: the institution buys the asset and sells it on at a disclosed, fixed profit paid in instalments. */
    MURABAHA,
    /** Benevolent loan: principal only, no profit; a flat fee may cover the actual cost of the service. */
    QARD_HASAN,
    IJARA, MUSHARAKAH, MUDARABAH;

    public boolean supported() {
        return this != MUDARABAH;
    }

    /** The institution acquires an asset first (alone, or its share) and the customer receives the asset, not money. */
    public boolean assetBased() {
        return this == MURABAHA || this == IJARA || this == MUSHARAKAH;
    }
}
