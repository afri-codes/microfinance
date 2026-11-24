package tz.com.microfinace.keySecrets.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.keySecrets.dto.DataKeyResponse;
import tz.com.microfinace.keySecrets.dto.KeyOperationRequest;
import tz.com.microfinace.keySecrets.dto.KeyOperationResponse;
import tz.com.microfinace.keySecrets.entities.DataKey;
import tz.com.microfinace.keySecrets.entities.KeyOperation;
import tz.com.microfinace.keySecrets.entities.KeyStatus;
import tz.com.microfinace.keySecrets.repositories.DataKeyRepository;
import tz.com.microfinace.keySecrets.repositories.KeyOperationRepository;
import tz.com.microfinace.tenant.entities.TenantStatus;
import tz.com.microfinace.tenant.services.TenantService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Key lifecycle for platform security staff (BP-52): inventory, keys past their rotation date (KPI target 0), rotation
 * and destruction under dual control, re-wrapping after a master key change. Nobody sees key material.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KeyManagementService {
    private final DataKeyRepository keyRepository;
    private final KeyOperationRepository operationRepository;
    private final DataKeys dataKeys;
    private final MasterKeys masterKeys;
    private final FieldEncryptionMaintenance maintenance;
    private final TenantService tenantService;

    @Transactional(readOnly = true)
    public List<DataKeyResponse> keys(AuthContext ctx) {
        requirePlatform(ctx);
        return keyRepository.findAllByOrderByScopeKeyAscPurposeAscKeyVersionDesc().stream().map(DataKeyResponse::of).toList();
    }

    @Transactional(readOnly = true)
    public List<DataKeyResponse> overdue(AuthContext ctx) {
        requirePlatform(ctx);
        return keyRepository.findByStatusAndRotateByBefore(KeyStatus.ACTIVE, LocalDate.now().plusDays(1)).stream().map(DataKeyResponse::of).toList();
    }

    @Transactional
    public KeyOperationResponse request(KeyOperationRequest r, AuthContext ctx) {
        requirePlatform(ctx);
        String scope = scope(r.scope());
        if (keyRepository.findByScopeKeyOrderByPurposeAscKeyVersionDesc(scope).isEmpty()) {
            throw new AfriException("No keys exist for " + scope, ResponseEnum.NOT_FOUND);
        }
        if (operationRepository.existsByScopeKeyAndStatus(scope, KeyOperation.Status.PENDING)) {
            throw new AfriException("A key operation for " + scope + " is already waiting for approval", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.action() == KeyOperation.Action.DESTROY) requireTerminated(scope);
        KeyOperation o = new KeyOperation();
        o.setScopeKey(scope);
        o.setAction(r.action());
        o.setStatus(KeyOperation.Status.PENDING);
        o.setReason(r.reason().trim());
        o.setCreatedBy(ctx.userId());
        return KeyOperationResponse.of(operationRepository.save(o), null);
    }

    @Transactional(readOnly = true)
    public List<KeyOperationResponse> pending(AuthContext ctx) {
        requirePlatform(ctx);
        return operationRepository.findByStatusOrderByCreatedAtDesc(KeyOperation.Status.PENDING).stream().map(o -> KeyOperationResponse.of(o, null)).toList();
    }

    /** The second person approves; the operation runs at once. */
    @Transactional
    public KeyOperationResponse decide(UUID operationId, boolean approve, String comment, AuthContext ctx) {
        requirePlatform(ctx);
        KeyOperation o = operationRepository.findById(operationId).orElseThrow(() -> new AfriException("Key operation not found", ResponseEnum.NOT_FOUND));
        if (o.getStatus() != KeyOperation.Status.PENDING) throw new AfriException("The operation is " + o.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(o.getCreatedBy(), ctx.userId());
        o.setStatus(approve ? KeyOperation.Status.APPROVED : KeyOperation.Status.REJECTED);
        o.setDecidedBy(ctx.userId());
        o.setDecidedAt(LocalDateTime.now());
        o.setDecisionComment(comment);
        String outcome = null;
        if (approve) {
            outcome = switch (o.getAction()) {
                case ROTATE -> rotate(o.getScopeKey());
                case DESTROY -> destroy(o.getScopeKey());
            };
            log.warn("Key operation {} {} for {} approved by {}: {}", o.getId(), o.getAction(), o.getScopeKey(), ctx.userId(), outcome);
        }
        return KeyOperationResponse.of(operationRepository.save(o), outcome);
    }

    /**
     * Re-wraps every data key under the current master key: after moving to Vault (keys wrapped by an environment key
     * are moved in), after a new environment key, or after the Vault Transit key was rotated (re-wrapped inside Vault).
     */
    @Transactional
    public int rewrap(AuthContext ctx) {
        requirePlatform(ctx);
        int changed = 0;
        for (DataKey k : keyRepository.findAllByOrderByScopeKeyAscPurposeAscKeyVersionDesc()) {
            if (k.getStatus() == KeyStatus.DESTROYED) continue;
            String wrapped = masterKeys.rewrap(k.getMasterKeyId(), k.getWrappedSecret(), k.getScopeKey());
            if (wrapped == null) continue;
            k.setWrappedSecret(wrapped);
            k.setMasterKeyId(masterKeys.currentId());
            keyRepository.save(k);
            changed++;
        }
        log.warn("Re-wrapped {} data key(s) under master key {}", changed, masterKeys.currentId());
        return changed;
    }

    /** Daily: keys past their rotation date are a BP-52 KPI (target 0) and a security finding. */
    @Scheduled(cron = "${security.keys.overdue-cron:0 30 6 * * *}")
    @SchedulerLock(name = "dataKeysOverdue", lockAtMostFor = "PT10M")
    public void warnOverdue() {
        List<DataKey> overdue = keyRepository.findByStatusAndRotateByBefore(KeyStatus.ACTIVE, LocalDate.now().plusDays(1));
        if (!overdue.isEmpty()) log.warn("SECURITY: {} data key(s) past their rotation date: {}", overdue.size(),
                overdue.stream().map(k -> k.getScopeKey() + "/" + k.getPurpose() + " v" + k.getKeyVersion()).toList());
    }

    private String rotate(String scope) {
        DataKey next = dataKeys.rotate(scope);
        var reencrypted = DataKeys.PLATFORM.equals(scope) ? java.util.Map.<String, Integer>of() : maintenance.reencrypt(UUID.fromString(scope));
        return "encryption key v" + next.getKeyVersion() + " active; re-encrypted " + reencrypted;
    }

    /** Crypto-shredding at tenant exit: without its keys the tenant's encrypted data can never be read again. */
    private String destroy(String scope) {
        requireTerminated(scope);
        List<DataKey> keys = keyRepository.findByScopeKeyOrderByPurposeAscKeyVersionDesc(scope);
        for (DataKey k : keys) {
            k.setStatus(KeyStatus.DESTROYED);
            k.setWrappedSecret(null);
            k.setMasterKeyId(null);
            k.setDestroyedAt(LocalDateTime.now());
        }
        keyRepository.saveAll(keys);
        dataKeys.forget(scope);
        return keys.size() + " key(s) destroyed";
    }

    private void requireTerminated(String scope) {
        if (DataKeys.PLATFORM.equals(scope)) throw new AfriException("Platform keys cannot be destroyed", ResponseEnum.VALIDATION_ERROR);
        if (tenantService.getTenant(UUID.fromString(scope)).getStatus() != TenantStatus.TERMINATED) {
            throw new AfriException("Keys are destroyed only for a terminated institution (its data becomes unreadable)", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private static String scope(String s) {
        if (DataKeys.PLATFORM.equalsIgnoreCase(s.trim())) return DataKeys.PLATFORM;
        try {
            return UUID.fromString(s.trim()).toString();
        } catch (IllegalArgumentException e) {
            throw new AfriException("Scope is a tenant id or PLATFORM", ResponseEnum.VALIDATION_ERROR);
        }
    }

    private static void requirePlatform(AuthContext ctx) {
        if (!ctx.isPlatform()) throw new AfriException("Key management is for platform security staff", ResponseEnum.FORBIDDEN);
    }
}
