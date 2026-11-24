package tz.com.microfinace.keySecrets.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tz.com.microfinace.keySecrets.entities.DataKey;
import tz.com.microfinace.keySecrets.entities.KeyPurpose;
import tz.com.microfinace.keySecrets.entities.KeyStatus;
import tz.com.microfinace.keySecrets.repositories.DataKeyRepository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-tenant data keys (BP-52): created on first use, unwrapped through the master key and kept in memory only. A key
 * is written in its own transaction so that it exists even if the business transaction that needed it rolls back.
 */
@Slf4j
@Service
public class DataKeys {
    public static final String PLATFORM = "PLATFORM";

    public record Key(UUID id, String scope, byte[] material) {
    }

    private final DataKeyRepository repository;
    private final MasterKeys masterKeys;
    private final TransactionTemplate own;
    private final Map<String, Key> active = new ConcurrentHashMap<>();
    private final Map<UUID, Key> byId = new ConcurrentHashMap<>();

    public DataKeys(DataKeyRepository repository, MasterKeys masterKeys, PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.masterKeys = masterKeys;
        this.own = new TransactionTemplate(transactionManager);
        this.own.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public static String scope(UUID tenantId) {
        return tenantId == null ? PLATFORM : tenantId.toString();
    }

    /** The key that encrypts or indexes new values of this tenant. */
    public Key active(UUID tenantId, KeyPurpose purpose) {
        String scope = scope(tenantId);
        return active.computeIfAbsent(scope + "|" + purpose, k -> own.execute(s -> load(scope, tenantId, purpose)));
    }

    /** The key a ciphertext names; refused once destroyed. */
    public Key byId(UUID keyId) {
        Key cached = byId.get(keyId);
        if (cached != null) return cached;
        DataKey k = repository.findById(keyId).orElseThrow(() -> new AfriException("Unknown data key", ResponseEnum.FAILED));
        if (k.getStatus() == KeyStatus.DESTROYED) throw new AfriException("The data key was destroyed; the value is gone", ResponseEnum.FAILED);
        return remember(k);
    }

    /** Drops the cached keys of a tenant after rotation or destruction (this node; others refresh on restart). */
    public void forget(String scope) {
        active.keySet().removeIf(k -> k.startsWith(scope + "|"));
        byId.values().removeIf(k -> k.scope().equals(scope));
    }

    private Key load(String scope, UUID tenantId, KeyPurpose purpose) {
        DataKey k = repository.findFirstByScopeKeyAndPurposeAndStatus(scope, purpose, KeyStatus.ACTIVE).orElse(null);
        if (k == null) {
            try {
                k = repository.saveAndFlush(newKey(scope, tenantId, purpose, 1));
                log.info("Created {} data key for {}", purpose, scope);
            } catch (DataIntegrityViolationException raced) {
                k = repository.findFirstByScopeKeyAndPurposeAndStatus(scope, purpose, KeyStatus.ACTIVE).orElseThrow();
            }
        }
        return remember(k);
    }

    DataKey newKey(String scope, UUID tenantId, KeyPurpose purpose, int version) {
        DataKey k = new DataKey();
        k.setScopeKey(scope);
        k.setTenantId(tenantId);
        k.setPurpose(purpose);
        k.setKeyVersion(version);
        k.setStatus(KeyStatus.ACTIVE);
        k.setMasterKeyId(masterKeys.currentId());
        k.setWrappedSecret(masterKeys.wrap(Aead.newKey(), scope));
        // index keys are not rotated (every blind index would change); encryption keys yearly
        k.setRotateBy(purpose == KeyPurpose.ENCRYPTION ? LocalDate.now().plusYears(1) : null);
        return k;
    }

    private Key remember(DataKey k) {
        Key key = new Key(k.getId(), k.getScopeKey(), masterKeys.unwrap(k.getMasterKeyId(), k.getWrappedSecret(), k.getScopeKey()));
        byId.put(k.getId(), key);
        return key;
    }

    /** A new encryption key; the old one only decrypts from now on. Values are re-encrypted as they are next saved. */
    public DataKey rotate(String scope) {
        DataKey current = repository.findFirstByScopeKeyAndPurposeAndStatus(scope, KeyPurpose.ENCRYPTION, KeyStatus.ACTIVE)
                .orElseThrow(() -> new AfriException("No active encryption key for " + scope, ResponseEnum.NOT_FOUND));
        current.setStatus(KeyStatus.RETIRED);
        current.setRetiredAt(LocalDateTime.now());
        repository.saveAndFlush(current);
        DataKey next = repository.save(newKey(scope, current.getTenantId(), KeyPurpose.ENCRYPTION, current.getKeyVersion() + 1));
        forget(scope);
        return next;
    }
}
