package tz.com.microfinace.savings.entities;

/** How money came in or went out; decides the cash, bank or mobile money ledger account. */
public enum Channel {
    CASH, MOBILE_MONEY, BANK, SYSTEM,
    /** Collected at a group meeting (BP-32), through the meeting clearing account. */
    GROUP_MEETING,
    /** Collected in the field by an officer (BP-31). */
    FIELD_CASH,
    /** At a banking agent (BP-73), against the agent's e-float. */
    AGENT,
    /** A cross-border remittance (BP-59), through remittances awaiting credit (2499) once screened and converted. */
    REMITTANCE,
    /** A card payment or cash withdrawal through the card processor (E-44), against the card scheme settlement (2494); authorised before it is posted. */
    CARD,
    /** A refund or compensation paid by the institution after a complaint (BP-43): an expense, approved by a second person. */
    COMPENSATION
}
