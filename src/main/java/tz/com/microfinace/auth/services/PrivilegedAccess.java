package tz.com.microfinace.auth.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.audit.services.AuditWriter;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.entities.PrivilegedAccessGrant;
import tz.com.microfinace.auth.entities.Role;
import tz.com.microfinace.auth.entities.User;
import tz.com.microfinace.auth.repositories.PrivilegedAccessGrantRepository;
import tz.com.microfinace.auth.repositories.RoleRepository;
import tz.com.microfinace.auth.repositories.UserRepository;
import tz.com.microfinace.fraud.entities.FraudAlert;
import tz.com.microfinace.fraud.services.FraudAlerts;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Just-in-time privileged access and break-glass (BP-52 "privileged access"). A person asks for a role for a few hours
 * with a reason and ticket; another person approves; the role is added for the window and removed when it ends, with
 * the person's sessions ended so the extra permissions do not linger. Break-glass skips the approval for up to an hour
 * in an emergency, raises an alert for the security officer, and is listed until someone reviews it.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PrivilegedAccess {
    static final int MAX_MINUTES = 480, BREAK_GLASS_MINUTES = 60;

    private final PrivilegedAccessGrantRepository grantRepository;
    private final RoleRepository roleRepository;
    private final UserRepository userRepository;
    private final RefreshTokenService refreshTokenService;
    private final AuditWriter auditWriter;
    @Autowired(required = false)
    private FraudAlerts fraudAlerts;

    public record GrantRequest(UUID roleId, String reason, String ticket, Integer minutes) {
    }

    @Transactional
    public PrivilegedAccessGrant request(GrantRequest r, AuthContext ctx) {
        Role role = role(r, ctx);
        int minutes = r.minutes() == null ? 60 : r.minutes();
        if (minutes < 5 || minutes > MAX_MINUTES) throw new AfriException("The window is 5 to " + MAX_MINUTES + " minutes", ResponseEnum.VALIDATION_ERROR);
        if (r.ticket() == null || r.ticket().isBlank()) throw new AfriException("Give the change or incident ticket", ResponseEnum.VALIDATION_ERROR);
        return grantRepository.save(grant(role, r, minutes, false, ctx));
    }

    @Transactional
    public PrivilegedAccessGrant decide(UUID grantId, boolean approve, AuthContext ctx) {
        PrivilegedAccessGrant g = find(grantId, ctx);
        if (g.getStatus() != PrivilegedAccessGrant.Status.REQUESTED) throw new AfriException("The request is " + g.getStatus(), ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(g.getUserId(), ctx.userId());
        g.setApprovedBy(ctx.userId());
        if (!approve) {
            g.setStatus(PrivilegedAccessGrant.Status.REJECTED);
            return grantRepository.save(g);
        }
        start(g);
        return grantRepository.save(g);
    }

    /** Emergency access without waiting for approval; the security officer is alerted at once. */
    @Transactional
    public PrivilegedAccessGrant breakGlass(GrantRequest r, AuthContext ctx) {
        Role role = role(r, ctx);
        if (r.reason().trim().length() < 20) throw new AfriException("Describe the emergency (at least 20 characters)", ResponseEnum.VALIDATION_ERROR);
        PrivilegedAccessGrant g = grant(role, r, BREAK_GLASS_MINUTES, true, ctx);
        start(g);
        g = grantRepository.save(g);
        if (fraudAlerts != null) {
            fraudAlerts.raise(new FraudAlerts.Signal(ctx.tenantId(), FraudAlert.Type.ADMIN_ABUSE, "BREAK_GLASS", FraudAlert.Subject.USER, ctx.userId(),
                    "user " + ctx.userId(), 70, "Break-glass access to " + role.getRoleName() + ": " + r.reason().trim(),
                    Map.of("grant", g.getId().toString(), "role", role.getRoleName()), "BREAK_GLASS:" + g.getId()));
        }
        log.warn("BREAK_GLASS user {} took {} for {} minutes: {}", ctx.userId(), role.getRoleName(), BREAK_GLASS_MINUTES, r.reason());
        return g;
    }

    @Transactional
    public PrivilegedAccessGrant revoke(UUID grantId, AuthContext ctx) {
        PrivilegedAccessGrant g = find(grantId, ctx);
        if (g.getStatus() != PrivilegedAccessGrant.Status.ACTIVE) throw new AfriException("The grant is " + g.getStatus(), ResponseEnum.VALIDATION_ERROR);
        end(g, PrivilegedAccessGrant.Status.REVOKED);
        return grantRepository.save(g);
    }

    /** A security officer reviews what was done under a break-glass grant (from the audit trail) and records the finding. */
    @Transactional
    public PrivilegedAccessGrant review(UUID grantId, String note, AuthContext ctx) {
        PrivilegedAccessGrant g = find(grantId, ctx);
        if (!g.isBreakGlass() || g.getReviewedBy() != null) throw new AfriException("Nothing to review", ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(g.getUserId(), ctx.userId());
        if (note == null || note.isBlank()) throw new AfriException("Record what the review found", ResponseEnum.VALIDATION_ERROR);
        g.setReviewedBy(ctx.userId());
        g.setReviewNote(note.trim());
        return grantRepository.save(g);
    }

    @Transactional(readOnly = true)
    public List<PrivilegedAccessGrant> open(AuthContext ctx) {
        return grantRepository.findTop200ByTenantIdAndStatusInOrderByCreatedAtDesc(ctx.tenantId(),
                EnumSet.of(PrivilegedAccessGrant.Status.REQUESTED, PrivilegedAccessGrant.Status.ACTIVE));
    }

    @Transactional(readOnly = true)
    public List<PrivilegedAccessGrant> unreviewedBreakGlass(AuthContext ctx) {
        return grantRepository.findTop200ByTenantIdAndBreakGlassTrueAndReviewedByIsNullOrderByCreatedAt(ctx.tenantId());
    }

    /** Scheduled run of {@link #expire()} on one pod at a time (ShedLock cannot lock a method that returns a value). */
    @Scheduled(fixedDelayString = "${security.privileged-access.expiry-ms:60000}")
    @SchedulerLock(name = "privilegedAccessExpiry", lockAtMostFor = "PT5M")
    @Transactional
    public void scheduledExpire() {
        expire();
    }

    @Transactional
    public int expire() {
        List<PrivilegedAccessGrant> due = grantRepository.findByStatusAndEndsAtBefore(PrivilegedAccessGrant.Status.ACTIVE, LocalDateTime.now());
        due.forEach(g -> {
            end(g, PrivilegedAccessGrant.Status.EXPIRED);
            grantRepository.save(g);
        });
        return due.size();
    }

    private void start(PrivilegedAccessGrant g) {
        User user = userRepository.findById(g.getUserId()).orElseThrow(() -> new AfriException("User not found", ResponseEnum.NOT_FOUND));
        Role role = roleRepository.findById(g.getRoleId()).orElseThrow(() -> new AfriException("Role not found", ResponseEnum.NOT_FOUND));
        boolean has = user.getRoles().stream().anyMatch(x -> x.getId().equals(role.getId()));
        if (!has) {
            user.getRoles().add(role);
            userRepository.save(user);
        }
        g.setRoleAdded(!has);
        g.setStatus(PrivilegedAccessGrant.Status.ACTIVE);
        g.setStartsAt(LocalDateTime.now());
        g.setEndsAt(g.getStartsAt().plusMinutes(g.getMinutes()));
        auditWriter.write(new AuditWriter.Entry(g.getTenantId(), "PRIVILEGED_ACCESS_GRANTED", "User", g.getUserId().toString(), null,
                (g.isBreakGlass() ? "BREAK_GLASS " : "") + role.getRoleName() + " until " + g.getEndsAt() + " (grant " + g.getId() + ")"));
    }

    private void end(PrivilegedAccessGrant g, PrivilegedAccessGrant.Status status) {
        if (g.isRoleAdded()) {
            userRepository.findById(g.getUserId()).ifPresent(u -> {
                u.getRoles().removeIf(x -> x.getId().equals(g.getRoleId()));
                userRepository.save(u);
            });
        }
        refreshTokenService.revokeAllForUser(g.getUserId(), "PRIVILEGED_ACCESS_ENDED");
        g.setStatus(status);
        g.setEndsAt(LocalDateTime.now().isBefore(g.getEndsAt()) ? LocalDateTime.now() : g.getEndsAt());
        auditWriter.write(new AuditWriter.Entry(g.getTenantId(), "PRIVILEGED_ACCESS_ENDED", "User", g.getUserId().toString(), null, status + " (grant " + g.getId() + ")"));
    }

    private PrivilegedAccessGrant grant(Role role, GrantRequest r, int minutes, boolean breakGlass, AuthContext ctx) {
        PrivilegedAccessGrant g = new PrivilegedAccessGrant();
        g.setTenantId(ctx.tenantId());
        g.setUserId(ctx.userId());
        g.setRoleId(role.getId());
        g.setRoleName(role.getRoleName());
        g.setReason(r.reason().trim());
        g.setTicket(r.ticket() == null ? null : r.ticket().trim());
        g.setMinutes(minutes);
        g.setBreakGlass(breakGlass);
        g.setCreatedBy(ctx.userId());
        return g;
    }

    private Role role(GrantRequest r, AuthContext ctx) {
        if (r == null || r.roleId() == null || r.reason() == null || r.reason().isBlank()) throw new AfriException("Give the role and the reason", ResponseEnum.VALIDATION_ERROR);
        return roleRepository.findInTenant(r.roleId(), ctx.tenantId()).orElseThrow(() -> new AfriException("Role not found", ResponseEnum.NOT_FOUND));
    }

    private PrivilegedAccessGrant find(UUID id, AuthContext ctx) {
        PrivilegedAccessGrant g = grantRepository.findById(id).orElseThrow(() -> new AfriException("Grant not found", ResponseEnum.NOT_FOUND));
        if (ctx.tenantId() != null && !ctx.tenantId().equals(g.getTenantId())) throw new AfriException("Grant not found", ResponseEnum.NOT_FOUND);
        return g;
    }
}
