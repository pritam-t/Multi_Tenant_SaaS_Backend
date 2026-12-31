package com.pritam.saasbackend.tenant.migration;

import com.pritam.saasbackend.tenant.domain.SchemaName;
import org.flywaydb.core.Flyway;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;

/**
 * Creates a tenant schema if needed and migrates it to the latest version (spec 8.7). Each schema
 * has its own Flyway history table. Safe to repeat: a finished migration is never run twice.
 */
@Component
public class TenantSchemaMigrator {

    public static final String LOCATION = "classpath:db/migration/tenant";

    private final DataSource dataSource;

    public TenantSchemaMigrator(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** Must not be called inside a transaction: Flyway uses its own connections. */
    public void migrate(String schemaName) {
        Flyway.configure()
                .dataSource(dataSource)
                .locations(LOCATION)
                .schemas(SchemaName.requireTenantSchema(schemaName))
                .createSchemas(true)
                .load()
                .migrate();
    }
}
