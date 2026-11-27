package tz.com.microfinace.tenant.services;

import tz.com.microfinace.tenant.entities.TenantStatus;

import java.util.List;
import java.util.UUID;

/**
 * Published (Spring application event) after a tenant is created, activated, suspended or reactivated, so other
 * packages can react without calling the tenant package directly, e.g. auth creating the first administrator
 * when a tenant is activated. Listen with {@code @TransactionalEventListener} to act only after the commit.
 */
public record TenantLifecycleEvent(Type type, UUID tenantId, String tenantCode, TenantStatus status,
                                   String contactName, String contactEmail, List<Administrator> administrators, UUID actorId) {
    public enum Type { CREATED, ACTIVATED, SUSPENDED, REACTIVATED, TERMINATED }

    /** A person to create an administrator account for. */
    public record Administrator(String name, String email, String phone) {
    }
}
