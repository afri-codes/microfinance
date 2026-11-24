package tz.com.microfinace.keySecrets.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.audit.services.AuditWriter;

import java.util.*;

/**
 * An institution's integration credentials (mobile money, SMS, credit bureau ...), kept in Vault KV at
 * {@code tenants/<tenant>/providers/<code>} (MF-DEV-06 4.4, BP-52). Write-only through the API: reading back shows
 * versions, dates and field names, never values. Integrations read them through {@link #read}, which is audited.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrationSecrets {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final VaultClient vault;
    private final AuditWriter auditWriter;

    public record Metadata(String provider, boolean stored, Integer version, String createdTime, String updatedTime, List<String> fields) {
    }

    public Metadata write(UUID tenantId, String provider, Map<String, String> values) {
        requireVault();
        String code = code(provider);
        if (values == null || values.isEmpty()) throw new AfriException("Give at least one field", ResponseEnum.VALIDATION_ERROR);
        values.forEach((k, v) -> {
            if (k == null || !k.matches("[A-Za-z][A-Za-z0-9_.-]{0,59}")) throw new AfriException("Invalid field name " + k, ResponseEnum.VALIDATION_ERROR);
            if (v == null || v.isBlank()) throw new AfriException("Field " + k + " is empty", ResponseEnum.VALIDATION_ERROR);
        });
        int version = vault.kvPut(path(tenantId, code), new TreeMap<>(values));
        auditWriter.write(new AuditWriter.Entry(tenantId, "UPDATE", "IntegrationSecret", code, null,
                JSON.writeValueAsString(Map.of("fields", new TreeSet<>(values.keySet()), "version", version))));
        log.info("Integration secret {} of {} stored (version {})", code, DataKeys.scope(tenantId), version);
        return metadata(tenantId, code);
    }

    public Metadata metadata(UUID tenantId, String provider) {
        requireVault();
        String code = code(provider);
        JsonNode meta = vault.kvMetadata(path(tenantId, code));
        if (meta == null) return new Metadata(code, false, null, null, null, List.of());
        Map<String, String> current = vault.kvGet(path(tenantId, code));
        return new Metadata(code, current != null, meta.path("data").path("current_version").asInt(), meta.path("data").path("created_time").asString(),
                meta.path("data").path("updated_time").asString(), current == null ? List.of() : List.copyOf(new TreeSet<>(current.keySet())));
    }

    /** For integrations only (never returned to a user); each read is audited. */
    public Map<String, String> read(UUID tenantId, String provider, String purpose) {
        requireVault();
        String code = code(provider);
        Map<String, String> values = vault.kvGet(path(tenantId, code));
        if (values == null) throw new AfriException("No " + code + " credentials are stored for this institution", ResponseEnum.NOT_FOUND);
        auditWriter.write(new AuditWriter.Entry(tenantId, "SECRET_READ", "IntegrationSecret", code, null,
                JSON.writeValueAsString(Map.of("purpose", purpose))));
        return values;
    }

    private void requireVault() {
        if (!vault.enabled()) {
            throw new AfriException("Integration secrets are kept in Vault only; enable it (security.vault.enabled)", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private static String code(String provider) {
        String code = provider == null ? "" : provider.trim().toLowerCase(Locale.ROOT);
        if (!code.matches("[a-z0-9][a-z0-9-]{1,39}")) throw new AfriException("Provider codes are 2-40 lower-case letters, digits or dashes",
                ResponseEnum.VALIDATION_ERROR);
        return code;
    }

    private static String path(UUID tenantId, String code) {
        return "tenants/" + DataKeys.scope(tenantId) + "/providers/" + code;
    }
}
