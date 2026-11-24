package tz.com.microfinace.privacy.entities;

/** Record types with a retention rule (BP-50); the clock starts at the trigger event. */
public enum RecordType {
    /** Identity, KYC and contact data: from the end of the relationship (customer CLOSED). */
    CUSTOMER_RECORD,
    /** SMS texts sent to customers: from when they were sent. */
    NOTIFICATION
}
