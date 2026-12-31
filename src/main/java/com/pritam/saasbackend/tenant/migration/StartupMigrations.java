package com.pritam.saasbackend.tenant.migration;

import com.pritam.saasbackend.tenant.domain.SchemaName;
import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.util.List;
import java.util.UUID;

/**
 * Runs in place of Boot's plain {@code flyway.migrate()}: public schema, template schema, then every
 * live tenant (spec 8.7). It happens before Hibernate starts and before the web server accepts
 * requests, so no request ever sees a schema older than the code.
 * <p>
 * Plain JDBC, because JPA does not exist yet at this point.
 */
@Component
public class StartupMigrations implements FlywayMigrationStrategy {

    private static final Logger log = LoggerFactory.getLogger(StartupMigrations.class);
    private static final int MAX_ERROR_LENGTH = 500;

    private final TenantSchemaMigrator migrator;
    private final JdbcClient jdbcClient;

    public StartupMigrations(TenantSchemaMigrator migrator, DataSource dataSource) {
        this.migrator = migrator;
        this.jdbcClient = JdbcClient.create(dataSource);
    }

    @Override
    public void migrate(Flyway publicFlyway) {
        // These two must succeed: without them the application itself cannot work.
        publicFlyway.migrate();
        migrator.migrate(SchemaName.TEMPLATE);
        migrateTenants();
    }

    record TenantRow(UUID id, String schemaName) {
    }

    /**
     * One broken tenant must not take the others down: it is marked MIGRATION_FAILED, which blocks
     * its logins, and is tried again at the next startup. Suspended tenants are skipped here and
     * migrated when they are activated, so this loop can never change a suspension.
     */
    void migrateTenants() {
        List<TenantRow> tenants = jdbcClient.sql("""
                SELECT id, schema_name FROM public.tenants
                WHERE status IN ('ACTIVE', 'MIGRATION_FAILED') ORDER BY created_at
                """).query(TenantRow.class).list();

        for (TenantRow tenant : tenants) {
            try {
                migrator.migrate(tenant.schemaName());
                jdbcClient.sql("""
                        UPDATE public.tenants SET status = 'ACTIVE', last_error = NULL, updated_at = now()
                        WHERE id = ? AND status = 'MIGRATION_FAILED'
                        """).param(tenant.id()).update();
            } catch (RuntimeException exception) {
                log.error("Migration failed for tenant {}; it stays unavailable", tenant.id(), exception);
                jdbcClient.sql("""
                        UPDATE public.tenants SET status = 'MIGRATION_FAILED', last_error = ?, updated_at = now()
                        WHERE id = ? AND status IN ('ACTIVE', 'MIGRATION_FAILED')
                        """).param(shorten(exception.getMessage())).param(tenant.id()).update();
            }
        }
        log.info("Checked migrations of {} tenant schemas", tenants.size());
    }

    static String shorten(String message) {
        if (message == null) {
            return "unknown";
        }
        return message.length() <= MAX_ERROR_LENGTH ? message : message.substring(0, MAX_ERROR_LENGTH);
    }
}
