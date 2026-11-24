package tz.com.microfinace.auth.entities;

/** Second factors (FR-IAM-01): an authenticator app, a code by SMS, or one of the user's one-time recovery codes. */
public enum MfaMethod {
    TOTP, SMS, RECOVERY_CODE,
    /** First sign-in after MFA became required: the user adds an authenticator app and proves it with its first code. */
    ENROLL
}
