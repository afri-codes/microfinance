package tz.com.microfinace.auth.entities;

/**
 * PLATFORM permissions (endpoints under /api/platform/) belong to the platform operator and can never be granted to
 * a role inside a tenant; TENANT permissions are what institutions use.
 */
public enum PermissionScope {
    PLATFORM, TENANT
}
