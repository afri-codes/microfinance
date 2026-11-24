package tz.com.microfinace.auth.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tz.com.microfinace.auth.dto.AccessChangeRequestResponse;
import tz.com.microfinace.auth.entities.AccessReview;
import tz.com.microfinace.auth.entities.AccessReviewItem;
import tz.com.microfinace.auth.entities.ApprovalStatus;
import tz.com.microfinace.auth.entities.User;
import tz.com.microfinace.auth.repositories.AccessReviewItemRepository;
import tz.com.microfinace.auth.repositories.AccessReviewRepository;
import tz.com.microfinace.auth.repositories.UserRepository;
import afriUtils.enums.UserType;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AccessReviewServiceTest {
    private final UUID tenantId = UUID.randomUUID();
    private final AuthContext security = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN"), auditor = new AuthContext(UUID.randomUUID(), tenantId, null, "ADMIN");
    private final Map<UUID, AccessReview> reviews = new HashMap<>();
    private final Map<UUID, AccessReviewItem> items = new LinkedHashMap<>();
    private final UserService users = mock(UserService.class);
    private final User teller = user("Asha", LocalDateTime.now().minusDays(2)), dormant = user("Baraka", LocalDateTime.now().minusDays(200));
    private AccessReviewService service;

    private static User user(String name, LocalDateTime lastLogin) {
        User u = User.builder().name(name).email(name.toLowerCase() + "@sacco.tz").type(UserType.ADMIN).approvalStatus(ApprovalStatus.APPROVED).lastLogin(lastLogin).build();
        u.setId(UUID.randomUUID());
        return u;
    }

    @BeforeEach
    void setUp() {
        AccessReviewRepository rr = mock(AccessReviewRepository.class);
        when(rr.save(any())).thenAnswer(i -> { AccessReview r = i.getArgument(0); if (r.getId() == null) r.setId(UUID.randomUUID()); reviews.put(r.getId(), r); return r; });
        when(rr.findByIdAndTenantId(any(), eq(tenantId))).thenAnswer(i -> Optional.ofNullable(reviews.get(i.getArgument(0))));
        when(rr.existsByTenantIdAndStatus(tenantId, AccessReview.Status.OPEN)).thenAnswer(i -> reviews.values().stream().anyMatch(r -> r.getStatus() == AccessReview.Status.OPEN));
        when(rr.findByStatusAndDueOnBefore(eq(AccessReview.Status.OPEN), any())).thenAnswer(i -> reviews.values().stream()
                .filter(r -> r.getStatus() == AccessReview.Status.OPEN && r.getDueOn().isBefore(i.getArgument(1))).toList());
        AccessReviewItemRepository ir = mock(AccessReviewItemRepository.class);
        when(ir.save(any())).thenAnswer(i -> { AccessReviewItem x = i.getArgument(0); if (x.getId() == null) x.setId(UUID.randomUUID()); items.put(x.getId(), x); return x; });
        when(ir.findById(any())).thenAnswer(i -> Optional.ofNullable(items.get(i.getArgument(0))));
        when(ir.findByReviewIdOrderByUserName(any())).thenAnswer(i -> items.values().stream().filter(x -> x.getReviewId().equals(i.getArgument(0))).toList());
        when(ir.findByReviewIdAndDecision(any(), any())).thenAnswer(i -> items.values().stream().filter(x -> x.getReviewId().equals(i.getArgument(0)) && x.getDecision() == i.getArgument(1)).toList());
        UserRepository ur = mock(UserRepository.class);
        User customer = user("Customer", null);
        customer.setType(UserType.CUSTOMER);
        when(ur.findByTenantId(tenantId)).thenReturn(List.of(teller, dormant, customer));
        AccessChangeRequestResponse change = new AccessChangeRequestResponse();
        change.setId(UUID.randomUUID());
        when(users.requestRoleChange(any(), any(), any())).thenReturn(change);
        service = new AccessReviewService(rr, ir, ur, users);
    }

    private AccessReviewItem item(User u) {
        return items.values().stream().filter(i -> i.getUserId().equals(u.getId())).findFirst().orElseThrow();
    }

    @Test
    void everyStaffUserIsReviewedBySomeoneElseAndTheReviewClosesFourEyes() {
        AccessReviewService.ReviewView v = service.start(new AccessReviewService.StartRequest("2026-Q4", LocalDate.now().plusDays(14), null), security);
        assertThat(v.items()).hasSize(2);
        assertThat(item(dormant).getDormant()).isTrue();
        assertThat(item(teller).getDormant()).isFalse();
        assertThatThrownBy(() -> service.start(new AccessReviewService.StartRequest("again", LocalDate.now().plusDays(1), null), security)).hasMessageContaining("open access review");

        AuthContext asTeller = new AuthContext(teller.getId(), tenantId, null, "ADMIN");
        assertThatThrownBy(() -> service.decide(item(teller).getId(), new AccessReviewService.DecisionRequest(AccessReviewItem.Decision.KEEP, null, null), asTeller))
                .hasMessageContaining("recertified by someone else");
        service.decide(item(teller).getId(), new AccessReviewService.DecisionRequest(AccessReviewItem.Decision.REDUCE, "Moved to front desk", Set.of(UUID.randomUUID())), security);
        assertThat(item(teller).getAccessChangeId()).isNotNull();
        assertThatThrownBy(() -> service.close(v.review().getId(), auditor)).hasMessageContaining("not reviewed yet");
        service.decide(item(dormant).getId(), new AccessReviewService.DecisionRequest(AccessReviewItem.Decision.LOCK, "Left the institution", null), security);
        verify(users).lockUser(dormant.getId(), security);
        assertThatThrownBy(() -> service.close(v.review().getId(), security)).hasMessageContaining("cannot approve a change you made");
        assertThat(service.close(v.review().getId(), auditor).review().getStatus()).isEqualTo(AccessReview.Status.CLOSED);
    }

    @Test
    void usersStillUnreviewedAfterTheDeadlineAreLocked() {
        AccessReviewService.ReviewView v = service.start(new AccessReviewService.StartRequest("2026-Q4", LocalDate.now().plusDays(1), null), security);
        service.decide(item(teller).getId(), new AccessReviewService.DecisionRequest(AccessReviewItem.Decision.KEEP, null, null), security);
        v.review().setDueOn(LocalDate.now().minusDays(1));
        assertThat(service.lockUnreviewed()).isEqualTo(1);
        assertThat(item(dormant).getDecision()).isEqualTo(AccessReviewItem.Decision.LOCKED_UNREVIEWED);
        verify(users).lockUser(eq(dormant.getId()), argThat(c -> c.userId() == null && tenantId.equals(c.tenantId())));
        verify(users, never()).lockUser(eq(teller.getId()), any());
    }
}
