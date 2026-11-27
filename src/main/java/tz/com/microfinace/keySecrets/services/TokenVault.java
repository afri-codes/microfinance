package tz.com.microfinace.keySecrets.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.audit.services.AuditWriter;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.keySecrets.entities.VaultToken;
import tz.com.microfinace.keySecrets.repositories.VaultTokenRepository;

import java.security.SecureRandom;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tokenisation vault (BP-52). {@link #tokenize} returns the token for a value (the same token each time), storing the
 * value encrypted with the institution's key. {@link #detokenize} gives the value back only to a caller with the
 * DETOKENIZE permission, records every call in the audit trail with its purpose, and refuses more than
 * {@code security.vault.detokenize-per-hour} calls per user per hour.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TokenVault {
    private static final String CHARS = "abcdefghijkmnpqrstuvwxyz23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final VaultTokenRepository repository;
    private final AuditWriter auditWriter;
    @Value("${security.vault.detokenize-per-hour:100}")
    private int perHour = 100;
    private final Map<String, int[]> usage = new ConcurrentHashMap<>();

    public record Tokenized(String token, VaultToken.Kind kind, String lastFour) {
    }

    @Transactional
    public Tokenized tokenize(UUID tenantId, VaultToken.Kind kind, String value) {
        if (tenantId == null || kind == null || value == null || value.isBlank()) throw new AfriException("Give the kind and the value", ResponseEnum.VALIDATION_ERROR);
        String normal = value.replaceAll("[\\s-]", "").toUpperCase();
        FieldCrypto crypto = crypto();
        String index = crypto.index(tenantId, "vault." + kind, normal);
        VaultToken t = repository.findByTenantIdAndKindAndValueIndex(tenantId, kind, index).orElseGet(() -> {
            VaultToken n = new VaultToken();
            n.setTenantId(tenantId);
            n.setKind(kind);
            n.setToken("tok_" + kind.name().toLowerCase() + "_" + random(24));
            n.setValueEnc(crypto.encrypt(tenantId, "vault." + kind, normal));
            n.setValueIndex(index);
            n.setLastFour(normal.length() <= 4 ? normal : normal.substring(normal.length() - 4));
            return repository.save(n);
        });
        return new Tokenized(t.getToken(), t.getKind(), t.getLastFour());
    }

    /** The value behind a token, for a stated purpose; audited and rate-limited per user. */
    @Transactional(readOnly = true)
    public String detokenize(String token, String purpose, AuthContext ctx) {
        if (purpose == null || purpose.isBlank()) throw new AfriException("State why the value is needed", ResponseEnum.VALIDATION_ERROR);
        VaultToken t = repository.findByToken(token == null ? "" : token.trim()).orElseThrow(() -> new AfriException("Unknown token", ResponseEnum.NOT_FOUND));
        if (ctx.tenantId() != null && !ctx.tenantId().equals(t.getTenantId())) throw new AfriException("Unknown token", ResponseEnum.NOT_FOUND);
        String key = ctx.userId() + ":" + (System.currentTimeMillis() / 3_600_000);
        int[] n = usage.computeIfAbsent(key, k -> new int[1]);
        synchronized (n) {
            if (++n[0] > perHour) {
                log.warn("DETOKENIZE_RATE_LIMIT user {} passed {} an hour", ctx.userId(), perHour);
                throw new AfriException("Too many detokenisations this hour", ResponseEnum.FORBIDDEN);
            }
        }
        usage.keySet().removeIf(k -> !k.endsWith(":" + (System.currentTimeMillis() / 3_600_000)));
        auditWriter.write(new AuditWriter.Entry(t.getTenantId(), "DETOKENIZE", "VaultToken", t.getToken(), null, purpose.trim()));
        return crypto().decrypt(t.getTenantId(), "vault." + t.getKind(), t.getValueEnc());
    }

    private static FieldCrypto crypto() {
        FieldCrypto c = FieldCrypto.get();
        if (c == null) throw new AfriException("Field encryption is not set up", ResponseEnum.FAILURE);
        return c;
    }

    private static String random(int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append(CHARS.charAt(RANDOM.nextInt(CHARS.length())));
        return b.toString();
    }
}
