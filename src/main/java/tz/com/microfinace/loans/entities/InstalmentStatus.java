package tz.com.microfinace.loans.entities;

/** PENDING until anything is paid; WAIVED for interest given up on early settlement. */
public enum InstalmentStatus {
    PENDING, PARTIALLY_PAID, PAID, WAIVED
}
