package tz.com.microfinace.product.entities;

/** Parts of a loan a repayment is allocated to; the product sets the order (default penalties, fees, interest, principal). */
public enum AllocationComponent {
    PENALTIES, FEES, INTEREST, PRINCIPAL
}
