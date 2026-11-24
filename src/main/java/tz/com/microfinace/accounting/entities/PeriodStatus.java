package tz.com.microfinace.accounting.entities;

/** Fiscal month status (BP-37 step 5); nothing is posted into a CLOSED period. */
public enum PeriodStatus {
    OPEN, CLOSED, REOPENED
}
