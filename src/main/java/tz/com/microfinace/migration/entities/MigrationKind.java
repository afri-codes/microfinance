package tz.com.microfinace.migration.entities;

/** The upload templates (FR-TEN-14), in load order: customers, their accounts and loans, then the legacy trial balance. */
public enum MigrationKind {
    CUSTOMER, SAVINGS_ACCOUNT, LOAN, LOAN_SCHEDULE, GL_BALANCE
}
