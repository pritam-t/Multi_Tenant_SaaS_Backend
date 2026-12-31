package com.pritam.saasbackend.tenant.domain;

/**
 * Tenant lifecycle. Mirrors {@code chk_tenants_status}.
 * <pre>
 * PROVISIONING -> ACTIVE <-> SUSPENDED
 *      |  ^          |  ^
 *      v  | retry    v  | next startup
 * PROVISIONING_FAILED   MIGRATION_FAILED
 * </pre>
 */
public enum TenantStatus {
    PROVISIONING,
    PROVISIONING_FAILED,
    ACTIVE,
    SUSPENDED,
    MIGRATION_FAILED
}
