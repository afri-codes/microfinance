package tz.com.microfinace.documentGeneration.entities;

/**
 * How the key facts reached the customer (BP-64 step 4). READ_ALOUD and AUDIO_RECORDING serve customers who cannot
 * read the statement: the officer reads the plain-language script, or a recording of it is played and kept.
 */
public enum DeliveryChannel {
    PRINTED, SMS, READ_ALOUD, AUDIO_RECORDING, APP
}
