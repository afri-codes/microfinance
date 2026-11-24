package tz.com.microfinace.fieldApp.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.fieldApp.entities.FieldDevice;
import tz.com.microfinace.fieldApp.repositories.FieldDeviceRepository;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Field devices (BP-31 step 1; security guide: device binding, remote wipe). An officer registers the phone; a
 * supervisor approves it; only an active device of that officer syncs. Revoked or wiped devices are refused, and a
 * wipe instruction is returned to the app at its next contact.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeviceService {
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final FieldDeviceRepository deviceRepository;

    public record RegisterRequest(String deviceId, String platform, String model, String publicKey) {
    }

    @Transactional
    public FieldDevice register(RegisterRequest r, AuthContext ctx) {
        UUID tenantId = tenant(ctx);
        if (r == null || r.deviceId() == null || r.deviceId().isBlank()) throw new AfriException("Give the device id", ResponseEnum.VALIDATION_ERROR);
        String id = r.deviceId().trim();
        FieldDevice existing = deviceRepository.findByTenantIdAndDeviceId(tenantId, id).orElse(null);
        if (existing != null) {
            if (!existing.getUserId().equals(ctx.userId())) throw new AfriException("The device is bound to another officer", ResponseEnum.FORBIDDEN);
            if (existing.getStatus() == FieldDevice.Status.PENDING || existing.getStatus() == FieldDevice.Status.ACTIVE) return existing;
            throw new AfriException("The device was " + existing.getStatus() + "; register it again under a new installation", ResponseEnum.VALIDATION_ERROR);
        }
        FieldDevice d = new FieldDevice();
        d.setTenantId(tenantId);
        d.setUserId(ctx.userId());
        d.setDeviceId(id);
        d.setPlatform(r.platform());
        d.setModel(r.model());
        d.setPublicKey(r.publicKey());
        String prefix;
        do {
            StringBuilder b = new StringBuilder("D");
            for (int i = 0; i < 4; i++) b.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            prefix = b.toString();
        } while (deviceRepository.existsByTenantIdAndReceiptPrefix(tenantId, prefix));
        d.setReceiptPrefix(prefix);
        d.setCreatedBy(ctx.userId());
        log.info("Field device {} registered by {}", id, ctx.userId());
        return deviceRepository.save(d);
    }

    @Transactional
    public FieldDevice approve(UUID id, AuthContext ctx) {
        FieldDevice d = find(id, ctx);
        if (d.getStatus() != FieldDevice.Status.PENDING) throw new AfriException("The device is " + d.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(d.getUserId(), ctx.userId());
        d.setStatus(FieldDevice.Status.ACTIVE);
        d.setApprovedBy(ctx.userId());
        d.setApprovedAt(LocalDateTime.now());
        return deviceRepository.save(d);
    }

    @Transactional
    public FieldDevice revoke(UUID id, boolean wipe, String reason, AuthContext ctx) {
        FieldDevice d = find(id, ctx);
        if (reason == null || reason.isBlank()) throw new AfriException("Say why (lost, stolen, officer left)", ResponseEnum.VALIDATION_ERROR);
        if (d.getStatus() == FieldDevice.Status.WIPED || d.getStatus() == FieldDevice.Status.REVOKED && !wipe) {
            throw new AfriException("The device is " + d.getStatus(), ResponseEnum.VALIDATION_ERROR);
        }
        d.setStatus(wipe ? FieldDevice.Status.WIPE_PENDING : FieldDevice.Status.REVOKED);
        d.setWipeRequestedBy(ctx.userId());
        d.setWipeReason(reason.trim());
        log.warn("FIELD_DEVICE_{} {} of {}: {}", wipe ? "WIPE" : "REVOKED", d.getDeviceId(), d.getUserId(), reason.trim());
        return deviceRepository.save(d);
    }

    /** The app confirms it erased its local data. */
    @Transactional
    public FieldDevice wiped(String deviceId, AuthContext ctx) {
        FieldDevice d = deviceRepository.findByTenantIdAndDeviceId(tenant(ctx), deviceId).orElseThrow(() -> new AfriException("Unknown device", ResponseEnum.NOT_FOUND));
        if (d.getStatus() != FieldDevice.Status.WIPE_PENDING) throw new AfriException("No wipe was requested", ResponseEnum.VALIDATION_ERROR);
        d.setStatus(FieldDevice.Status.WIPED);
        d.setLastSeenAt(LocalDateTime.now());
        return deviceRepository.save(d);
    }

    @Transactional(readOnly = true)
    public List<FieldDevice> list(FieldDevice.Status status, AuthContext ctx) {
        UUID tenantId = tenant(ctx);
        return status == null ? deviceRepository.findAll().stream().filter(d -> d.getTenantId().equals(tenantId)).toList()
                : deviceRepository.findByTenantIdAndStatusOrderByCreatedAt(tenantId, status);
    }

    /** The officer's active device; refused otherwise, with the wipe instruction when one is pending. */
    @Transactional
    public FieldDevice requireActive(String deviceId, AuthContext ctx) {
        FieldDevice d = deviceRepository.findByTenantIdAndDeviceId(tenant(ctx), deviceId == null ? "" : deviceId.trim())
                .orElseThrow(() -> new AfriException("Register this device first", ResponseEnum.FORBIDDEN));
        if (!d.getUserId().equals(ctx.userId())) throw new AfriException("The device is bound to another officer", ResponseEnum.FORBIDDEN);
        if (d.getStatus() == FieldDevice.Status.WIPE_PENDING) throw new AfriException("WIPE: erase the local data on this device", ResponseEnum.FORBIDDEN);
        if (d.getStatus() != FieldDevice.Status.ACTIVE) throw new AfriException("The device is " + d.getStatus() + (d.getStatus() == FieldDevice.Status.PENDING
                ? "; a supervisor approves it first" : ""), ResponseEnum.FORBIDDEN);
        d.setLastSeenAt(LocalDateTime.now());
        return deviceRepository.save(d);
    }

    /** Receipts are numbered per device (FR-FLD-04): PREFIX-NNNNNN, each used once. */
    void useReceipt(FieldDevice d, String receiptNo) {
        if (receiptNo == null || !receiptNo.matches(java.util.regex.Pattern.quote(d.getReceiptPrefix()) + "-\\d{1,9}")) {
            throw new AfriException("Receipt numbers of this device are " + d.getReceiptPrefix() + "-NNNNNN", ResponseEnum.VALIDATION_ERROR);
        }
        long n = Long.parseLong(receiptNo.substring(d.getReceiptPrefix().length() + 1));
        d.setLastReceiptNo(Math.max(d.getLastReceiptNo(), n));
        deviceRepository.save(d);
    }

    private FieldDevice find(UUID id, AuthContext ctx) {
        return deviceRepository.findByIdAndTenantId(id, tenant(ctx)).orElseThrow(() -> new AfriException("Device not found", ResponseEnum.NOT_FOUND));
    }

    static UUID tenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
