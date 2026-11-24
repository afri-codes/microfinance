package tz.com.microfinace.integration.entities;

/** OK: the bureau answered (a file with no accounts is OK too). The others explain why there is no report. */
public enum EnquiryStatus {
    OK, NO_CONSENT, NOT_CONFIGURED, FAILED
}
