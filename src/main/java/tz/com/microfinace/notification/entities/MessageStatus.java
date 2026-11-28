package tz.com.microfinace.notification.entities;

/** QUEUED = handed to notification-service; SKIPPED = not sent, with the reason; DEFERRED = held for the end of quiet hours (BP-44). */
public enum MessageStatus {
    QUEUED, SKIPPED, FAILED, DEFERRED,
    /** The operator confirmed the SMS reached the phone (delivery receipt, BP-44). */
    DELIVERED
}
