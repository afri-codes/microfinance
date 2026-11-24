package tz.com.microfinace.compliance.entities;

/** What real-time monitoring decided (BP-61 step 4). HOLD and BLOCK apply to money going out only. */
public enum AmlOutcome {
    ALLOW, ALERT, HOLD, BLOCK
}
