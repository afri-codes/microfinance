package tz.com.microfinace.tenant.entities;

/** How a tenant's data is isolated, decided by its plan (MF-DEV-02 section 5.1). */
public enum TenancyModel {
    SHARED_SCHEMA, SCHEMA_PER_TENANT, DEDICATED_DATABASE
}
