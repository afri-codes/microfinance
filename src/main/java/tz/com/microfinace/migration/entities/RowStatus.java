package tz.com.microfinace.migration.entities;

/** PENDING = not checked since upload; VALID = passed the last trial load; INVALID = see the error; LOADED = created at cut-over. */
public enum RowStatus {
    PENDING, VALID, INVALID, LOADED
}
