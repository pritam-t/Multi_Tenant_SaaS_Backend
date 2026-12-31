package com.pritam.saasbackend.db;

import com.pritam.saasbackend.support.IntegrationTest;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

/**
 * The context only starts if Flyway migrated the empty container database to head
 * and Hibernate's {@code ddl-auto=validate} accepted every entity mapping.
 * The explicit checks below cover what {@code validate} does not: column lengths,
 * nullability and unique constraints.
 */
@IntegrationTest
class FlywaySchemaIntegrationTest {

    @Autowired
    private Flyway flyway;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Environment environment;

    @Test
    void shouldMigrateEmptyDatabaseToHead() {

        MigrationInfo[] applied = flyway.info().applied();

        assertThat(applied).isNotEmpty();
        assertThat(applied)
                .allSatisfy(migration ->
                        assertThat(migration.getState()).isEqualTo(MigrationState.SUCCESS));
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void shouldReadMigrationsOnlyFromPublicLocation() {

        assertThat(Arrays.stream(flyway.getConfiguration().getLocations())
                .map(Object::toString))
                .containsExactly("classpath:db/migration/public");
    }

    @Test
    void shouldInheritSchemaSafetySettingsFromMainConfig() {

        assertThat(environment.getProperty("spring.jpa.hibernate.ddl-auto"))
                .isEqualTo("validate");
        assertThat(environment.getProperty("spring.jpa.open-in-view"))
                .isEqualTo("false");
    }

    @Test
    void shouldCreateTenantsTableMatchingTheEntity() {

        List<Map<String, Object>> columns = jdbcTemplate.queryForList("""
                SELECT column_name, data_type, character_maximum_length, is_nullable
                FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'tenants'
                ORDER BY ordinal_position
                """);

        assertThat(columns)
                .extracting(
                        column -> column.get("column_name"),
                        column -> column.get("data_type"),
                        column -> column.get("character_maximum_length"),
                        column -> column.get("is_nullable"))
                .containsExactly(
                        tuple("id", "uuid", null, "NO"),
                        tuple("name", "character varying", 100, "NO"),
                        tuple("slug", "character varying", 100, "NO"),
                        tuple("schema_name", "character varying", 100, "NO"),
                        tuple("status", "character varying", 30, "NO"),
                        tuple("created_at", "timestamp with time zone", null, "NO"),
                        tuple("updated_at", "timestamp with time zone", null, "NO"),
                        tuple("last_error", "character varying", 500, "YES"));
    }

    @Test
    void shouldEnforceTenantUniqueConstraintsInTheDatabase() {

        List<String> uniqueConstraints = jdbcTemplate.queryForList("""
                SELECT conname
                FROM pg_constraint
                WHERE conrelid = 'public.tenants'::regclass AND contype = 'u'
                ORDER BY conname
                """, String.class);

        assertThat(uniqueConstraints)
                .as("the display name may repeat; the slug is the identifier")
                .containsExactly("uk_tenants_schema_name", "uk_tenants_slug");
    }

    @Test
    void shouldReconcilePlatformUsersTableWithTheEntity() {

        List<Map<String, Object>> columns = jdbcTemplate.queryForList("""
                SELECT column_name, data_type, character_maximum_length, is_nullable
                FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'platform_users'
                ORDER BY ordinal_position
                """);

        assertThat(columns)
                .extracting(
                        column -> column.get("column_name"),
                        column -> column.get("data_type"),
                        column -> column.get("character_maximum_length"),
                        column -> column.get("is_nullable"))
                .containsExactly(
                        tuple("id", "uuid", null, "NO"),
                        tuple("email", "character varying", 255, "NO"),
                        tuple("password_hash", "character varying", 255, "NO"),
                        tuple("status", "character varying", 30, "NO"),
                        tuple("created_at", "timestamp with time zone", null, "NO"),
                        tuple("updated_at", "timestamp with time zone", null, "NO"),
                        tuple("platform_role", "character varying", 30, "NO"),
                        tuple("tokens_valid_after", "timestamp with time zone", null, "YES"));
    }

    @Test
    void shouldMakePlatformUserEmailUniqueIgnoringCase() {

        assertThat(jdbcTemplate.queryForList("""
                SELECT conname
                FROM pg_constraint
                WHERE conrelid = 'public.platform_users'::regclass AND contype = 'u'
                """, String.class))
                .as("the case-sensitive UNIQUE(email) from V2 is replaced by a lower(email) index")
                .isEmpty();

        assertThat(jdbcTemplate.queryForObject("""
                SELECT indexdef
                FROM pg_indexes
                WHERE schemaname = 'public' AND indexname = 'uk_platform_users_email_lower'
                """, String.class))
                .contains("UNIQUE")
                .contains("lower((email)::text)");

        String local = "case-" + UUID.randomUUID();
        insertPlatformUser(local + "@Example.com", "SUPER_ADMIN");

        assertThatThrownBy(() -> insertPlatformUser(local + "@example.COM", "SUPER_ADMIN"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldRestrictPlatformRoleToKnownValues() {

        assertThatThrownBy(() -> insertPlatformUser("role-" + UUID.randomUUID() + "@example.com", "TENANT_ADMIN"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_platform_users_platform_role");
    }

    @Test
    void shouldDefaultPlatformRoleToSuperAdmin() {

        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO public.platform_users (id, email, password_hash, status, created_at, updated_at)
                VALUES (?, ?, 'hash', 'ACTIVE', now(), now())
                """, id, "default-role-" + id + "@example.com");

        assertThat(jdbcTemplate.queryForObject(
                "SELECT platform_role FROM public.platform_users WHERE id = ?", String.class, id))
                .isEqualTo("SUPER_ADMIN");
    }

    private void insertPlatformUser(String email, String platformRole) {
        jdbcTemplate.update("""
                INSERT INTO public.platform_users
                    (id, email, password_hash, status, platform_role, created_at, updated_at)
                VALUES (?, ?, 'hash', 'ACTIVE', ?, now(), now())
                """, UUID.randomUUID(), email, platformRole);
    }

    @Test
    void shouldCreateAuditLogTable() {

        List<Map<String, Object>> columns = jdbcTemplate.queryForList("""
                SELECT column_name, data_type, character_maximum_length, is_nullable
                FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'audit_log'
                ORDER BY ordinal_position
                """);

        assertThat(columns)
                .extracting(
                        column -> column.get("column_name"),
                        column -> column.get("data_type"),
                        column -> column.get("character_maximum_length"),
                        column -> column.get("is_nullable"))
                .containsExactly(
                        tuple("id", "uuid", null, "NO"),
                        tuple("actor_type", "character varying", 30, "NO"),
                        tuple("actor_id", "uuid", null, "YES"),
                        tuple("actor_email", "character varying", 255, "YES"),
                        tuple("tenant_id", "uuid", null, "YES"),
                        tuple("action", "character varying", 100, "NO"),
                        tuple("target_type", "character varying", 50, "YES"),
                        tuple("target_id", "character varying", 100, "YES"),
                        tuple("details", "jsonb", null, "NO"),
                        tuple("ip", "character varying", 45, "YES"),
                        tuple("created_at", "timestamp with time zone", null, "NO"));
    }

    @Test
    void shouldConstrainAuditLogActorTypeAndIndexByTenantAndTime() {

        assertThat(jdbcTemplate.queryForList("""
                SELECT conname
                FROM pg_constraint
                WHERE conrelid = 'public.audit_log'::regclass AND contype IN ('c', 'f')
                """, String.class))
                .as("only the actor_type CHECK; deliberately no foreign keys")
                .containsExactly("chk_audit_log_actor_type");

        assertThat(jdbcTemplate.queryForObject("""
                SELECT indexdef
                FROM pg_indexes
                WHERE schemaname = 'public' AND indexname = 'idx_audit_log_tenant_created'
                """, String.class))
                .contains("(tenant_id, created_at)");
    }
}
