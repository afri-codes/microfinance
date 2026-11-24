package tz.com.microfinace.savings.entities;

/** Who may operate the account (BP-12 step 2). */
public enum Mandate {
    /** The account holder. */
    SINGLE,
    /** Any one of the joint holders. */
    ANY_ONE,
    /** All joint holders together. */
    ALL_TO_SIGN
}
