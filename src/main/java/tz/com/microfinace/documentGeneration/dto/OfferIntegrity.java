package tz.com.microfinace.documentGeneration.dto;

/** Whether each stored file still has the SHA-256 recorded when it was made; null when there is no such file. */
/**
 * @param sealed         the signed copy carries the institution's PAdES signature (E-20)
 * @param sealIntact     that signature verifies over the bytes it covers
 * @param sealedBy       the signing certificate's subject
 */
public record OfferIntegrity(String offerNo, Boolean offerIntact, Boolean signedIntact, String offerSha256, String signedSha256,
                             Boolean sealed, Boolean sealIntact, String sealedBy) {
}
