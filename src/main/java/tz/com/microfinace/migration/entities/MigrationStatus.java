package tz.com.microfinace.migration.entities;

/**
 * Migration batch lifecycle (BP-01 data migration): files are uploaded (DRAFT), a trial load passes with a clean
 * reconciliation (CHECKED), a second person signs it off (APPROVED), and the cut-over loads it for real (COMPLETED).
 * A new upload sends a CHECKED or APPROVED batch back to DRAFT.
 */
public enum MigrationStatus {
    DRAFT, CHECKED, APPROVED, COMPLETED, CANCELLED
}
