package tz.com.microfinace.auth.services;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.auth.dto.AccessChangeDto;
import tz.com.microfinace.auth.entities.AccessChangeRequest;
import tz.com.microfinace.auth.entities.AccessReview;
import tz.com.microfinace.auth.entities.AccessReviewItem;
import tz.com.microfinace.auth.entities.ApprovalStatus;
import tz.com.microfinace.auth.entities.Role;
import tz.com.microfinace.auth.entities.User;
import tz.com.microfinace.auth.repositories.AccessReviewItemRepository;
import tz.com.microfinace.auth.repositories.AccessReviewRepository;
import tz.com.microfinace.auth.repositories.UserRepository;
import tz.com.microfinace.common.DocumentNumbers;
import tz.com.microfinace.common.SystemUserTypes;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Access recertification (BP-41). A review lists every approved staff user of the institution with the roles they hold,
 * marking those who have not signed in for a while as dormant. A reviewer other than the user decides: KEEP, REDUCE
 * (opens a role change, approved by a second person like any other) or LOCK. Users still unreviewed at the deadline are
 * locked by the daily job. Someone other than who started the review closes it once every user is decided.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccessReviewService {
    private final AccessReviewRepository reviewRepository;
    private final AccessReviewItemRepository itemRepository;
    private final UserRepository userRepository;
    private final UserService userService;

    public record StartRequest(String period, LocalDate dueOn, Integer dormantDays) {
    }

    public record DecisionRequest(AccessReviewItem.Decision decision, String comment, Set<UUID> keepRoleIds) {
    }

    public record ReviewView(AccessReview review, Map<AccessReviewItem.Decision, Long> progress, List<AccessReviewItem> items) {
    }

    @Transactional
    public ReviewView start(StartRequest r, AuthContext ctx) {
        UUID tenantId = requireTenant(ctx);
        if (r == null || r.period() == null || r.period().isBlank() || r.dueOn() == null) throw new AfriException("Give the period and the deadline", ResponseEnum.VALIDATION_ERROR);
        if (!r.dueOn().isAfter(LocalDate.now())) throw new AfriException("The deadline is in the future", ResponseEnum.VALIDATION_ERROR);
        if (reviewRepository.existsByTenantIdAndStatus(tenantId, AccessReview.Status.OPEN)) throw new AfriException("Finish the open access review first", ResponseEnum.VALIDATION_ERROR);
        int dormantDays = r.dormantDays() == null ? 90 : r.dormantDays();
        if (dormantDays < 1) throw new AfriException("Dormant days are at least 1", ResponseEnum.VALIDATION_ERROR);
        AccessReview review = new AccessReview();
        review.setTenantId(tenantId);
        review.setReviewNo(DocumentNumbers.next("AXR", no -> reviewRepository.existsByTenantIdAndReviewNo(tenantId, no)));
        review.setPeriod(r.period().trim());
        review.setDueOn(r.dueOn());
        review.setDormantDays(dormantDays);
        review.setStartedBy(ctx.userId());
        review.setCreatedBy(ctx.userId());
        review = reviewRepository.save(review);
        LocalDateTime dormantBefore = LocalDateTime.now().minusDays(dormantDays);
        for (User u : userRepository.findByTenantId(tenantId)) {
            if (u.getDeletedAt() != null || u.getType() == null || !SystemUserTypes.STAFF.contains(u.getType()) || u.getApprovalStatus() != ApprovalStatus.APPROVED) continue;
            AccessReviewItem i = new AccessReviewItem();
            i.setReviewId(review.getId());
            i.setUserId(u.getId());
            i.setUserName(u.getName());
            i.setEmail(u.getEmail());
            i.setBranchId(u.getBranchId());
            i.setRoles(u.getRoles().stream().map(Role::getRoleName).sorted().collect(Collectors.joining(", ")));
            i.setLastLogin(u.getLastLogin());
            i.setDormant(u.getLastLogin() == null || u.getLastLogin().isBefore(dormantBefore));
            i.setLocked(Boolean.TRUE.equals(u.getIsLocked()));
            i.setCreatedBy(ctx.userId());
            itemRepository.save(i);
        }
        return get(review.getId(), ctx);
    }

    @Transactional
    public AccessReviewItem decide(UUID itemId, DecisionRequest r, AuthContext ctx) {
        AccessReviewItem i = itemRepository.findById(itemId).orElseThrow(() -> new AfriException("Review item not found", ResponseEnum.NOT_FOUND));
        AccessReview review = find(i.getReviewId(), ctx);
        if (review.getStatus() != AccessReview.Status.OPEN) throw new AfriException("The review is closed", ResponseEnum.VALIDATION_ERROR);
        if (i.getDecision() != AccessReviewItem.Decision.PENDING) throw new AfriException("Already decided: " + i.getDecision(), ResponseEnum.VALIDATION_ERROR);
        if (i.getUserId().equals(ctx.userId())) throw new AfriException("Your own access is recertified by someone else", ResponseEnum.FORBIDDEN);
        if (r == null || r.decision() == null || r.decision() == AccessReviewItem.Decision.PENDING || r.decision() == AccessReviewItem.Decision.LOCKED_UNREVIEWED) {
            throw new AfriException("Decide KEEP, REDUCE or LOCK", ResponseEnum.VALIDATION_ERROR);
        }
        if (r.decision() != AccessReviewItem.Decision.KEEP && (r.comment() == null || r.comment().isBlank())) throw new AfriException("Give the reason", ResponseEnum.VALIDATION_ERROR);
        switch (r.decision()) {
            case REDUCE -> {
                if (r.keepRoleIds() == null || r.keepRoleIds().isEmpty()) throw new AfriException("List the roles the user keeps (to remove all access, LOCK)", ResponseEnum.VALIDATION_ERROR);
                i.setAccessChangeId(userService.requestRoleChange(i.getUserId(), new AccessChangeDto(r.keepRoleIds(), "Access review " + review.getReviewNo() + ": " + r.comment().trim()), ctx).getId());
            }
            case LOCK -> {
                userService.lockUser(i.getUserId(), ctx);
                i.setLocked(true);
            }
            default -> { }
        }
        i.setDecision(r.decision());
        i.setDecidedBy(ctx.userId());
        i.setDecidedAt(LocalDateTime.now());
        i.setComment(r.comment() == null || r.comment().isBlank() ? null : r.comment().trim());
        return itemRepository.save(i);
    }

    @Transactional
    public ReviewView close(UUID reviewId, AuthContext ctx) {
        AccessReview review = find(reviewId, ctx);
        if (review.getStatus() != AccessReview.Status.OPEN) throw new AfriException("The review is closed", ResponseEnum.VALIDATION_ERROR);
        AccessChangeRequest.requireDifferent(review.getStartedBy(), ctx.userId());
        int pending = itemRepository.findByReviewIdAndDecision(review.getId(), AccessReviewItem.Decision.PENDING).size();
        if (pending > 0) throw new AfriException(pending + " user(s) are not reviewed yet; they are locked at the deadline", ResponseEnum.VALIDATION_ERROR);
        review.setStatus(AccessReview.Status.CLOSED);
        review.setClosedBy(ctx.userId());
        review.setClosedAt(LocalDateTime.now());
        reviewRepository.save(review);
        return get(review.getId(), ctx);
    }

    /** Scheduled run of {@link #lockUnreviewed()} on one pod at a time (ShedLock cannot lock a method that returns a value). */
    @Scheduled(cron = "${auth.access-review-cron:0 45 0 * * *}")
    @SchedulerLock(name = "unreviewedAccess", lockAtMostFor = "PT10M")
    @Transactional
    public void scheduledLockUnreviewed() {
        lockUnreviewed();
    }

    /** Daily: users still unreviewed after the deadline are locked (their access was not recertified). */
    @Transactional
    public int lockUnreviewed() {
        int n = 0;
        for (AccessReview review : reviewRepository.findByStatusAndDueOnBefore(AccessReview.Status.OPEN, LocalDate.now())) {
            AuthContext system = new AuthContext(null, review.getTenantId(), null, "SYSTEM");
            for (AccessReviewItem i : itemRepository.findByReviewIdAndDecision(review.getId(), AccessReviewItem.Decision.PENDING)) {
                try {
                    userService.lockUser(i.getUserId(), system);
                } catch (AfriException e) {
                    log.warn("ACCESS_REVIEW {}: could not lock {}: {}", review.getReviewNo(), i.getUserId(), e.getMessage());
                }
                i.setLocked(true);
                i.setDecision(AccessReviewItem.Decision.LOCKED_UNREVIEWED);
                i.setDecidedAt(LocalDateTime.now());
                i.setComment("Not recertified by " + review.getDueOn());
                itemRepository.save(i);
                n++;
            }
        }
        if (n > 0) log.warn("ACCESS_REVIEW: {} unreviewed user(s) locked after the deadline", n);
        return n;
    }

    @Transactional(readOnly = true)
    public List<AccessReview> reviews(AuthContext ctx) {
        return reviewRepository.findByTenantIdOrderByCreatedAtDesc(requireTenant(ctx));
    }

    @Transactional(readOnly = true)
    public ReviewView get(UUID reviewId, AuthContext ctx) {
        AccessReview review = find(reviewId, ctx);
        List<AccessReviewItem> items = itemRepository.findByReviewIdOrderByUserName(review.getId());
        Map<AccessReviewItem.Decision, Long> progress = new EnumMap<>(AccessReviewItem.Decision.class);
        for (AccessReviewItem i : items) progress.merge(i.getDecision(), 1L, Long::sum);
        return new ReviewView(review, progress, items);
    }

    private AccessReview find(UUID id, AuthContext ctx) {
        return reviewRepository.findByIdAndTenantId(id, requireTenant(ctx)).orElseThrow(() -> new AfriException("Access review not found", ResponseEnum.NOT_FOUND));
    }

    private static UUID requireTenant(AuthContext ctx) {
        if (ctx.tenantId() == null) throw new AfriException("Sign in as the institution's staff", ResponseEnum.FORBIDDEN);
        return ctx.tenantId();
    }
}
