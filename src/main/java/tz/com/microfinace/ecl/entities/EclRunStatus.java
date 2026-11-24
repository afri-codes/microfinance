package tz.com.microfinace.ecl.entities;

/** CALCULATED waits for review and the finance manager; APPROVED is posted; a newer run SUPERSEDES one not yet approved. */
public enum EclRunStatus {
    CALCULATED, APPROVED, REJECTED, SUPERSEDED
}
