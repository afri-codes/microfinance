package tz.com.microfinace.keySecrets.services;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Master keys that wrap the tenants' data keys (envelope encryption, BP-52).
 * <p>
 * With Vault enabled (production), wrapping is done by Vault's Transit engine with a key derived per tenant: the
 * master key never leaves Vault and no person sees it. Otherwise (a developer's machine) the master keys come from
 * {@code MF_MASTER_KEYS=id1:base64-32-bytes[,id2:...]}, the first being current. Data keys wrapped by an environment
 * key stay readable while that key is configured, until they are re-wrapped into Vault.
 */
@Slf4j
@Component
public class MasterKeys {
    /** Public development key: it only protects data on a developer's machine. */
    static final String DEV_KEYS = "dev-1:bWljcm9maW5hbmNlLWRldi1tYXN0ZXIta2V5LTAwMDE=";
    private static final String VAULT = "vault:";

    private final VaultClient vault;
    private final Map<String, byte[]> keys = new LinkedHashMap<>();
    private String envCurrentId;

    @Value("${security.keys.master:${MF_MASTER_KEYS:" + DEV_KEYS + "}}")
    private String configured;

    public MasterKeys(VaultClient vault) {
        this.vault = vault;
    }

    @PostConstruct
    void load() {
        for (String entry : configured.split(",")) {
            if (entry.isBlank()) continue;
            String[] parts = entry.trim().split(":", 2);
            byte[] key = Base64.getDecoder().decode(parts[1].trim());
            if (key.length != 32) throw new IllegalStateException("Master key " + parts[0] + " must be 32 bytes (base64)");
            keys.put(parts[0].trim(), key);
            if (envCurrentId == null) envCurrentId = parts[0].trim();
        }
        if (vault.enabled()) {
            int version = vault.latestVersion(); // fails fast when Vault or the key is not there
            log.info("Data keys are wrapped by Vault Transit {} (version {})", vault.masterKeyId(), version);
        } else if (configured.equals(DEV_KEYS)) {
            log.warn("SECURITY: using the PUBLIC development master key. Fine on a developer machine only; any shared or production "
                    + "environment must enable Vault (security.vault.enabled) before the first customer is stored");
        }
    }

    public String currentId() {
        return vault.enabled() ? vault.masterKeyId() : envCurrentId;
    }

    public String wrap(byte[] dataKey, String scope) {
        if (vault.enabled()) return vault.encrypt(dataKey, scope);
        return Base64.getEncoder().encodeToString(Aead.encrypt(keys.get(envCurrentId), dataKey, "datakey|" + scope));
    }

    public byte[] unwrap(String masterKeyId, String wrapped, String scope) {
        if (masterKeyId.startsWith(VAULT)) return vault.decrypt(wrapped, scope);
        byte[] master = keys.get(masterKeyId);
        if (master == null) throw new IllegalStateException("Master key " + masterKeyId + " is not configured; keep it until re-wrapping is done");
        return Aead.decrypt(master, Base64.getDecoder().decode(wrapped), "datakey|" + scope);
    }

    /**
     * The data key wrapped by the current master key: moved from an environment key into Vault (or to the current
     * environment key), or, when already in Vault, re-wrapped inside Vault under its latest key version. Null when
     * nothing changes.
     */
    public String rewrap(String masterKeyId, String wrapped, String scope) {
        if (masterKeyId.equals(currentId())) {
            if (!vault.enabled() || !masterKeyId.startsWith(VAULT) || version(wrapped) >= vault.latestVersion()) return null;
            return vault.rewrap(wrapped, scope);
        }
        return wrap(unwrap(masterKeyId, wrapped, scope), scope);
    }

    /** vault:v3:... -> 3 */
    static int version(String vaultCiphertext) {
        String[] parts = vaultCiphertext.split(":");
        return parts.length > 2 && parts[1].startsWith("v") ? Integer.parseInt(parts[1].substring(1)) : 0;
    }
}
