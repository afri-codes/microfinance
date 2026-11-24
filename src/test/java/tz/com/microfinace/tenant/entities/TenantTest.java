package tz.com.microfinace.tenant.entities;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TenantTest {
    private final UUID maker = UUID.randomUUID();
    private final UUID checker = UUID.randomUUID();
    private final LocalDateTime now = LocalDateTime.of(2026, 11, 13, 10, 0);

    @Test
    void creatorCannotActivateTheirOwnTenant() {
        Tenant tenant = pendingTenant();
        assertThatThrownBy(() -> tenant.activate(maker, now))
                .isInstanceOf(AfriException.class)
                .hasMessage("You cannot approve a change you made")
                .extracting(e -> ((AfriException) e).getRespEnum()).isEqualTo(ResponseEnum.FORBIDDEN);
        assertThat(tenant.getStatus()).isEqualTo(TenantStatus.PENDING);
    }

    @Test
    void anotherAdminActivatesAndIsRecorded() {
        Tenant tenant = pendingTenant();
        tenant.activate(checker, now);
        assertThat(tenant.getStatus()).isEqualTo(TenantStatus.ACTIVE);
        assertThat(tenant.getActivatedBy()).isEqualTo(checker);
        assertThat(tenant.getActivatedAt()).isEqualTo(now);
    }

    @Test
    void anActiveTenantCannotBeActivatedAgain() {
        Tenant tenant = pendingTenant();
        tenant.activate(checker, now);
        assertThatThrownBy(() -> tenant.activate(UUID.randomUUID(), now)).hasMessageContaining("Tenant is ACTIVE");
    }

    @Test
    void suspendsAndReactivatesOnlyFromTheRightStatus() {
        Tenant tenant = pendingTenant();
        assertThatThrownBy(() -> tenant.suspend("Unpaid invoices")).hasMessageContaining("Tenant is PENDING");

        tenant.activate(checker, now);
        tenant.suspend("Unpaid invoices");
        assertThat(tenant.getStatus()).isEqualTo(TenantStatus.SUSPENDED);
        assertThat(tenant.getStatusReason()).isEqualTo("Unpaid invoices");
        assertThatThrownBy(() -> tenant.requireCanApply(StatusAction.SUSPEND)).isInstanceOf(AfriException.class);

        tenant.reactivate();
        assertThat(tenant.getStatus()).isEqualTo(TenantStatus.ACTIVE);
        assertThat(tenant.getStatusReason()).isNull();
    }

    @Test
    void statusRequestCannotBeDecidedByItsMakerOrTwice() {
        Tenant tenant = pendingTenant();
        TenantStatusRequest request = new TenantStatusRequest();
        request.setTenant(tenant);
        request.setAction(StatusAction.SUSPEND);
        request.setStatus(RequestStatus.PENDING_APPROVAL);
        request.setCreatedBy(maker);

        assertThatThrownBy(() -> request.decide(maker, true, now)).hasMessage("You cannot approve a change you made");
        request.decide(checker, false, now);
        assertThat(request.getStatus()).isEqualTo(RequestStatus.REJECTED);
        assertThat(request.getDecidedBy()).isEqualTo(checker);
        assertThatThrownBy(() -> request.decide(UUID.randomUUID(), true, now)).hasMessageContaining("already REJECTED");
    }

    private Tenant pendingTenant() {
        Tenant tenant = new Tenant();
        tenant.setCode("mwanga");
        tenant.setStatus(TenantStatus.PENDING);
        tenant.setCreatedBy(maker);
        return tenant;
    }
}
