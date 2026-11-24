package tz.com.microfinace.audit.services;

import tz.com.microfinace.audit.entities.AuditRecord;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** SHA-256 over the previous hash and every stored field of the record: changing any field, or the order, breaks the chain. */
public final class AuditHashing {
    private AuditHashing() {
    }

    public static String hash(String prevHash, long chainIndex, AuditRecord r) {
        String canonical = Stream.of(prevHash, chainIndex, r.getId(), r.getTenantId(), r.getOccurredAt(), r.getActorId(), r.getActorType(),
                        r.getAction(), r.getOperation(), r.getEntityType(), r.getEntityId(), r.getOldValue(), r.getNewValue(), r.getIp(),
                        r.getDevice(), r.getCorrelationId())
                .map(v -> Objects.toString(v, "")).collect(Collectors.joining("\u001f"));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
