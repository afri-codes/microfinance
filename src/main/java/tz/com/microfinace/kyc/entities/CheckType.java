package tz.com.microfinace.kyc.entities;

public enum CheckType {
    NATIONAL_ID, FACE_MATCH, LIVENESS, ADDRESS,
    /** Fields read from the ID document compared with what was typed (BP-08 step 1). */
    OCR
}
