package tz.com.microfinace.compliance.entities;

/** A held outbound payment: waiting, released to go ahead, or blocked for good. */
public enum HoldState {
    NONE, HELD, RELEASED, BLOCKED
}
