package tz.com.microfinace.customer.entities;

/** Customer changes that need a second person's approval (BP-07 controls, BP-11). */
public enum ChangeRequestType {
    SENSITIVE_UPDATE, STATUS_CHANGE, MERGE
}
