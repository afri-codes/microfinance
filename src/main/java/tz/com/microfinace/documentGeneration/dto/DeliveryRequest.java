package tz.com.microfinace.documentGeneration.dto;

import tz.com.microfinace.documentGeneration.entities.DeliveryChannel;

import java.util.UUID;

/** language: the offer's (the customer's) language; audioFileId for AUDIO_RECORDING. */
public record DeliveryRequest(DeliveryChannel channel, String language, UUID audioFileId, String note) {
}
