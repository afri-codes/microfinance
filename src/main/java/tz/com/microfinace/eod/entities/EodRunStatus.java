package tz.com.microfinace.eod.entities;

/** BLOCKED = pre-checks found open items; FAILED = a step failed. Both are resumed by running the same date again. */
public enum EodRunStatus {
    RUNNING, BLOCKED, FAILED, COMPLETED
}
