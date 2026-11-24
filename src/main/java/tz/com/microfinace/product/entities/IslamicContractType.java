package tz.com.microfinace.product.entities;

/**
 * Islamic contract a financing product is sold under (FR-PRD-09, BP-67). Murabaha and Qard Hasan run on the lending
 * engine; Ijara and the profit-and-loss sharing contracts need their own accounting and cannot be published yet.
 */
public enum IslamicContractType {
    /** Cost-plus sale: the institution buys the asset and sells it on at a disclosed, fixed profit paid in instalments. */
    MURABAHA,
    /** Benevolent loan: principal only, no profit; a flat fee may cover the actual cost of the service. */
    QARD_HASAN,
    IJARA, MUSHARAKAH, MUDARABAH;

    public boolean supported() {
        return this == MURABAHA || this == QARD_HASAN;
    }
}
