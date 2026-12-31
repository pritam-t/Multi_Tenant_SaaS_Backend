package com.pritam.saasbackend.tenant.migration;

import com.pritam.saasbackend.support.IntegrationTest;
import com.pritam.saasbackend.support.TestApi;
import com.pritam.saasbackend.support.TestApi.TestTenant;
import com.pritam.saasbackend.tenant.domain.SchemaName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

/** Tenant migrations: same result in every schema, repeatable, and one failure stays contained. */
@IntegrationTest
class TenantMigrationIntegrationTest {

    @Autowired
    private TestApi api;

    @Autowired
    private TenantSchemaMigrator migrator;

    @Autowired
    private StartupMigrations startupMigrations;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void everyTenantGetsItsOwnIdenticalTables() throws Exception {
        TestTenant first = api.createTenant();
        TestTenant second = api.createTenant();

        assertThat(columns(first.schema())).isNotEmpty()
                .isEqualTo(columns(second.schema()))
                .isEqualTo(columns(SchemaName.TEMPLATE));
        assertThat(jdbcTemplate.queryForList("""
                SELECT table_name FROM information_schema.tables WHERE table_schema = ? ORDER BY table_name
                """, String.class, first.schema()))
                .containsExactly("flyway_schema_history", "role_permissions", "roles", "user_roles", "users");
    }

    @Test
    void tenantTablesNeverCarryATenantId() {
        assertThat(columns(SchemaName.TEMPLATE)).noneMatch(row -> "tenant_id".equals(row.get("column_name")));
    }

    @Test
    void migratingTwiceChangesNothing() throws Exception {
        TestTenant tenant = api.createTenant();
        List<Map<String, Object>> before = history(tenant.schema());

        migrator.migrate(tenant.schema());

        assertThat(history(tenant.schema())).isEqualTo(before);
    }

    @Test
    void tenantAdminHoldsEverySeededPermissionAndTenantUserHoldsNone() {
        // Other tests add TEST_ codes to the shared database.
        List<String> seeded = jdbcTemplate.queryForList(
                "SELECT code FROM public.permissions WHERE code NOT LIKE 'TEST!_%' ESCAPE '!'", String.class);

        assertThat(jdbcTemplate.queryForList("""
                SELECT rp.permission_code FROM t_template.role_permissions rp
                JOIN t_template.roles r ON r.id = rp.role_id WHERE r.name = 'TENANT_ADMIN'
                """, String.class)).containsExactlyInAnyOrderElementsOf(seeded).hasSize(8);
        assertThat(jdbcTemplate.queryForList("""
                SELECT r.name, r.system_role, count(rp.permission_code) AS permissions FROM t_template.roles r
                LEFT JOIN t_template.role_permissions rp ON r.id = rp.role_id GROUP BY r.id ORDER BY r.name
                """)).extracting(row -> row.get("name"), row -> row.get("system_role"), row -> row.get("permissions"))
                .containsExactly(tuple("TENANT_ADMIN", true, 8L), tuple("TENANT_USER", true, 0L));
    }

    @Test
    void templateSchemaNeverHoldsUsers() throws Exception {
        api.createTenant();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM t_template.users", Integer.class)).isZero();
    }

    @Test
    void oneBrokenTenantDoesNotStopTheOthersAndRecoversLater() throws Exception {
        TestTenant broken = api.createTenant();
        TestTenant healthy = api.createTenant();
        // Real failure: tables without a history table, which Flyway refuses to touch.
        rename(broken, "flyway_schema_history", "history_backup");

        startupMigrations.migrateTenants();

        assertThat(status(broken)).isEqualTo("MIGRATION_FAILED");
        assertThat(lastError(broken)).isNotBlank();
        assertThat(status(healthy)).isEqualTo("ACTIVE");

        rename(broken, "history_backup", "flyway_schema_history");
        startupMigrations.migrateTenants();

        assertThat(status(broken)).isEqualTo("ACTIVE");
        assertThat(lastError(broken)).isNull();
    }

    @Test
    void startupNeverTouchesASuspendedTenant() throws Exception {
        TestTenant suspended = api.createTenant();
        jdbcTemplate.update("UPDATE public.tenants SET status = 'SUSPENDED' WHERE id = ?", suspended.id());

        startupMigrations.migrateTenants();

        assertThat(status(suspended)).isEqualTo("SUSPENDED");
    }

    private void rename(TestTenant tenant, String from, String to) {
        jdbcTemplate.execute("ALTER TABLE " + tenant.schema() + "." + from + " RENAME TO " + to);
    }

    private String status(TestTenant tenant) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM public.tenants WHERE id = ?", String.class, tenant.id());
    }

    private String lastError(TestTenant tenant) {
        return jdbcTemplate.queryForObject(
                "SELECT last_error FROM public.tenants WHERE id = ?", String.class, tenant.id());
    }

    private List<Map<String, Object>> columns(String schema) {
        return jdbcTemplate.queryForList("""
                SELECT table_name, column_name, data_type, character_maximum_length, is_nullable
                FROM information_schema.columns WHERE table_schema = ? ORDER BY table_name, ordinal_position
                """, schema);
    }

    private List<Map<String, Object>> history(String schema) {
        return jdbcTemplate.queryForList(
                "SELECT installed_rank, version, checksum FROM " + schema + ".flyway_schema_history ORDER BY 1");
    }
}
