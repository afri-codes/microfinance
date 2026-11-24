package tz.com.microfinace.documentGeneration.entities;

/** ISSUED waits for the customer; SIGNED accepted it; a newer offer SUPERSEDES an unsigned one. */
public enum OfferStatus {
    ISSUED, SIGNED, DECLINED, EXPIRED, SUPERSEDED
}
