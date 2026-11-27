package tz.com.microfinace.tenant.entities;

/**
 * How a tenant's data is isolated, decided by its plan (MF-DEV-02 section 5.1). Only SHARED_SCHEMA is offered: every
 * table carries tenant_id, every query is limited to the caller's tenant, and PostgreSQL row-level security (migration
 * V2, security.rls.enabled) refuses rows of another tenant even if a query forgets the filter. Schema-per-tenant and
 * dedicated databases stay listed for a later release; no plan may use them until their provisioning exists.
 */
public enum TenancyModel {
    SHARED_SCHEMA, SCHEMA_PER_TENANT, DEDICATED_DATABASE;

    public boolean offered() {
        return this == SHARED_SCHEMA;
    }
}
