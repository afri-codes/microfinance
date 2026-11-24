package tz.com.microfinace.privacy.entities;

/** Where the customer gave or changed consent (evidence differs: signature, OTP, voice log). */
public enum ConsentChannel {
    BRANCH, FIELD, MOBILE_APP, USSD, WEB, CALL_CENTRE,
    /** A keyword reply such as STOP (BP-44). */
    SMS
}
