package tz.com.microfinace.payment.services;

import tz.com.microfinace.payment.entities.RailSettings;

import java.util.Optional;

/**
 * A scheme adapter (BP-58 step 4, architecture "PaymentRail"): asks the scheme for the name on an account, and sends
 * a signed pacs.008, answering with the scheme's pacs.002. TIPS, Mojaloop (FSPIOP), PAPSS or a bank's host-to-host
 * link each map their own wire format to these two calls.
 */
public interface PaymentRail {
    /** The account holder's name as the scheme knows it; empty when the scheme cannot say. */
    Optional<String> payeeName(RailSettings rail, String account, String agent);

    /** Sends the signed message; returns the scheme's pacs.002 (an instant scheme answers at once). */
    String send(RailSettings rail, String pacs008, String signature);
}
