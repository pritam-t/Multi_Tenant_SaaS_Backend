package com.pritam.saasbackend.tenant.domain;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The only place that builds or accepts a tenant schema name (spec 8.6). Names are generated from
 * the tenant UUID, never from user input; every consumer still validates, because the value is
 * used as an SQL identifier. The same rule is a CHECK constraint on {@code public.tenants}.
 */
public final class SchemaName {

    public static final String PUBLIC = "public";

    /**
     * Reference copy of the tenant tables, migrated at startup and never holding data. Hibernate
     * validates the tenant entities against it. It cannot collide with a tenant: "template" is not hex.
     */
    public static final String TEMPLATE = "t_template";

    private static final Pattern TENANT_SCHEMA = Pattern.compile("t_[a-z0-9]{6,40}");
    private static final int UUID_HEX_CHARS = 12;

    private SchemaName() {
    }

    public static String forTenant(UUID tenantId) {
        return requireTenantSchema("t_" + tenantId.toString().replace("-", "").substring(0, UUID_HEX_CHARS));
    }

    public static String requireTenantSchema(String name) {
        if (name == null || !TENANT_SCHEMA.matcher(name).matches()) {
            // The rejected value is not repeated: it may be hostile input on its way into a log.
            throw new IllegalArgumentException("Not a valid tenant schema name");
        }
        return name;
    }

    /** A schema a connection may be pointed at: a tenant schema or {@code public}. */
    public static String requireRoutable(String name) {
        return PUBLIC.equals(name) ? name : requireTenantSchema(name);
    }
}
