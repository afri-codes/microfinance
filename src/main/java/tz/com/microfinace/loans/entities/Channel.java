package tz.com.microfinace.loans.entities;

/** How money is paid out or received. */
public enum Channel {
    CASH, MOBILE_MONEY, BANK,
    /** From the borrower's savings, by an approved offset (BP-28 step 6), through the offset clearing account. */
    SAVINGS_OFFSET,
    /** From a new loan that refinances this one (BP-25), through the refinance clearing account. */
    REFINANCE,
    /** Collected at a group meeting (BP-32): the meeting's handover is received once into the meeting clearing account. */
    GROUP_MEETING,
    /** Collected in the field by an officer (BP-31): held as cash with field officers until handed over. */
    FIELD_CASH,
    /** At a banking agent (BP-73): against the agent's e-float. */
    AGENT,
    /** Paid out on a bank or instant-payment rail (BP-58): held in outbound clearing until the scheme settles it. */
    RAIL,
    /**
     * Paid to the input supplier, not the farmer (BP-70): against a confirmed delivery note, through the supplier
     * payable until the supplier is paid.
     */
    VALUE_CHAIN,
    /**
     * A Murabaha sale (BP-67): the asset the institution bought for the customer leaves its books; nothing is paid out,
     * the supplier was paid when the asset was bought.
     */
    ISLAMIC_ASSET,
    /**
     * Owed to a BNPL merchant for the customer's purchase (BP-69): through the merchant payable until the merchant is
     * settled net of its discount fee; a merchant refund comes back the same way.
     */
    MERCHANT,
    /** A cross-border remittance instructed to repay the loan (BP-59), through remittances awaiting credit. */
    REMITTANCE
}
