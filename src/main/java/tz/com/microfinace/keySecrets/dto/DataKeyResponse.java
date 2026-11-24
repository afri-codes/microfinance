package tz.com.microfinace.keySecrets.dto;

import tz.com.microfinace.keySecrets.entities.DataKey;
import tz.com.microfinace.keySecrets.entities.KeyPurpose;
import tz.com.microfinace.keySecrets.entities.KeyStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** Key inventory: never the key material, wrapped or not. */
public record DataKeyResponse(UUID id, String scope, KeyPurpose purpose, int version, KeyStatus status, String masterKeyId, LocalDateTime createdAt,
                              LocalDate rotateBy, LocalDateTime retiredAt, LocalDateTime destroyedAt) {
    public static DataKeyResponse of(DataKey k) {
        return new DataKeyResponse(k.getId(), k.getScopeKey(), k.getPurpose(), k.getKeyVersion(), k.getStatus(), k.getMasterKeyId(), k.getCreatedAt(),
                k.getRotateBy(), k.getRetiredAt(), k.getDestroyedAt());
    }
}
