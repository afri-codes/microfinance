package tz.com.microfinace.savings.entities;

/** A hold stops applying when released by a user or when its expiry date passes. */
public enum HoldStatus {
    ACTIVE, RELEASED, EXPIRED
}
