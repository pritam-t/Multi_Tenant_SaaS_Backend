package com.pritam.saasbackend.tenant.application;

import com.pritam.saasbackend.support.IntegrationTest;
import com.pritam.saasbackend.support.Parallel;
import com.pritam.saasbackend.support.TestApi;
import com.pritam.saasbackend.support.TestApi.TestTenant;
import com.pritam.saasbackend.tenant.domain.SchemaName;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;

import static com.pritam.saasbackend.support.TestApi.PASSWORD;
import static com.pritam.saasbackend.support.TestApi.tenantBody;
import static com.pritam.saasbackend.support.TestApi.uniqueEmail;
import static com.pritam.saasbackend.support.TestApi.uniqueSlug;
import static com.pritam.saasbackend.support.web.ApiErrorAssertions.assertErrorBody;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tenant lifecycle through {@code /platform/tenants}: create, fail, retry, suspend, activate. */
@IntegrationTest
class TenantProvisioningIntegrationTest {

    private static final String TENANTS = "/platform/tenants";

    @Autowired
    private TestApi api;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String token;

    @BeforeEach
    void createSuperAdmin() {
        token = api.platformToken();
    }

    @Test
    void createsASchemaWithRolesAndOneAdminAndAuditsIt() throws Exception {
        String slug = uniqueSlug();
        JsonNode body = api.json(create(slug)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(content().string(not(containsString("t_")))));
        UUID id = UUID.fromString(body.get("id").asString());
        String schema = SchemaName.forTenant(id);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT schema_name FROM public.tenants WHERE id = ?", String.class, id)).isEqualTo(schema);
        assertThat(jdbcTemplate.queryForList("""
                SELECT r.name FROM %1$s.users u JOIN %1$s.user_roles ur ON ur.user_id = u.id
                JOIN %1$s.roles r ON r.id = ur.role_id
                """.formatted(schema), String.class)).containsExactly("TENANT_ADMIN");
        assertThat(jdbcTemplate.queryForObject("SELECT password_hash FROM " + schema + ".users", String.class))
                .startsWith("$2").isNotEqualTo(PASSWORD);
        assertThat(audit(id)).containsExactly("TENANT_CREATED");
    }

    @Test
    void twoTenantsMayShareANameButNotASlug() throws Exception {
        String slug = uniqueSlug();
        create(slug).andExpect(status().isCreated());

        assertErrorBody(create(slug), 409, "TENANT_SLUG_TAKEN", TENANTS);
        api.call(HttpMethod.POST, TENANTS, token, Map.of("name", "Company " + slug, "slug", uniqueSlug(),
                "adminEmail", uniqueEmail("a"), "initialPassword", PASSWORD)).andExpect(status().isCreated());
    }

    @Test
    void parallelRequestsForOneSlugCreateOneTenant() throws Exception {
        String slug = uniqueSlug();
        Callable<Integer> attempt = () -> create(slug).andReturn().getResponse().getStatus();

        assertThat(Parallel.run(List.of(attempt, attempt, attempt)))
                .containsExactlyInAnyOrder(201, 409, 409);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "x; DROP SCHEMA public CASCADE", "a\"b", "UPPER", "ab", "1abc", "public", "t_x' OR '1'='1", "../etc"
    })
    void hostileOrReservedSlugsAreRejected(String slug) throws Exception {
        assertErrorBody(create(slug), 400, "VALIDATION_FAILED", TENANTS);
    }

    @Test
    void weakAdminPasswordIsRejectedAndNotEchoed() throws Exception {
        assertErrorBody(api.call(HttpMethod.POST, TENANTS, token, Map.of("name", "X", "slug", uniqueSlug(),
                "adminEmail", uniqueEmail("a"), "initialPassword", "short-pw")), 400, "VALIDATION_FAILED", TENANTS)
                .andExpect(content().string(not(containsString("short-pw"))));
    }

    @Test
    void failureIsVisibleAndRetrySucceeds() throws Exception {
        String slug = uniqueSlug();
        // Real failure: the tenant migration references this table.
        jdbcTemplate.execute("ALTER TABLE public.permissions RENAME TO permissions_away");
        try {
            assertErrorBody(create(slug), 500, "PROVISIONING_FAILED", TENANTS)
                    .andExpect(content().string(not(containsString("permissions"))));
        } finally {
            jdbcTemplate.execute("ALTER TABLE public.permissions_away RENAME TO permissions");
        }
        UUID id = idOf(slug);
        assertThat(statusOf(id)).isEqualTo("PROVISIONING_FAILED");
        assertThat(audit(id)).containsExactly("TENANT_PROVISIONING_FAILED");

        retry(id).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));

        assertThat(audit(id)).containsExactly("TENANT_PROVISIONING_FAILED", "TENANT_CREATED");
        assertThat(userCount(id)).isEqualTo(1);
    }

    @Test
    void failureAfterTheMigrationCanBeRetriedToo() throws Exception {
        TestTenant tenant = api.createTenant();
        // The state after a crash between step 2 and step 3: schema complete, no admin.
        jdbcTemplate.update("DELETE FROM " + tenant.schema() + ".users");
        jdbcTemplate.update("UPDATE public.tenants SET status = 'PROVISIONING_FAILED' WHERE id = ?", tenant.id());

        retry(tenant.id()).andExpect(status().isOk());

        assertThat(statusOf(tenant.id())).isEqualTo("ACTIVE");
        assertThat(userCount(tenant.id())).isEqualTo(1);
    }

    @Test
    void parallelRetriesCreateOneAdmin() throws Exception {
        TestTenant tenant = api.createTenant();
        jdbcTemplate.update("DELETE FROM " + tenant.schema() + ".users");
        jdbcTemplate.update("UPDATE public.tenants SET status = 'PROVISIONING_FAILED' WHERE id = ?", tenant.id());
        Callable<Integer> attempt = () -> retry(tenant.id()).andReturn().getResponse().getStatus();

        assertThat(Parallel.run(List.of(attempt, attempt, attempt)))
                .containsExactlyInAnyOrder(200, 409, 409);
        assertThat(userCount(tenant.id())).isEqualTo(1);
    }

    @Test
    void stuckProvisioningCanBeRetriedOnlyAfterAWhile() throws Exception {
        TestTenant tenant = api.createTenant();
        jdbcTemplate.update("DELETE FROM " + tenant.schema() + ".users");
        jdbcTemplate.update("UPDATE public.tenants SET status = 'PROVISIONING', updated_at = now() WHERE id = ?",
                tenant.id());
        retry(tenant.id()).andExpect(status().isConflict());

        jdbcTemplate.update("UPDATE public.tenants SET updated_at = now() - interval '6 minutes' WHERE id = ?",
                tenant.id());
        retry(tenant.id()).andExpect(status().isOk());
    }

    @Test
    void activeOrUnknownTenantCannotBeRetried() throws Exception {
        TestTenant tenant = api.createTenant();
        assertErrorBody(retry(tenant.id()), 409, "TENANT_STATE_CONFLICT", retryPath(tenant.id()));

        UUID unknown = UUID.randomUUID();
        assertErrorBody(retry(unknown), 404, "NOT_FOUND", retryPath(unknown));
    }

    @Test
    void suspendActivateAndRenameAreAudited() throws Exception {
        TestTenant tenant = api.createTenant();

        patch(tenant.id(), Map.of("status", "SUSPENDED")).andExpect(jsonPath("$.status").value("SUSPENDED"));
        patch(tenant.id(), Map.of("status", "SUSPENDED")).andExpect(status().isOk());
        patch(tenant.id(), Map.of("status", "ACTIVE")).andExpect(jsonPath("$.status").value("ACTIVE"));
        patch(tenant.id(), Map.of("name", " New Name ")).andExpect(jsonPath("$.name").value("New Name"));

        assertThat(audit(tenant.id()))
                .containsExactly("TENANT_CREATED", "TENANT_SUSPENDED", "TENANT_ACTIVATED", "TENANT_UPDATED");
    }

    @Test
    void internalStatesCannotBeSetByHand() throws Exception {
        TestTenant tenant = api.createTenant();
        String path = TENANTS + "/" + tenant.id();

        assertErrorBody(patch(tenant.id(), Map.of("status", "PROVISIONING")), 409, "TENANT_STATE_CONFLICT", path);
        assertErrorBody(patch(tenant.id(), Map.of("status", "NONSENSE")), 400, "MALFORMED_REQUEST", path);
        assertErrorBody(patch(tenant.id(), Map.of("name", " ")), 400, "VALIDATION_FAILED", path);
    }

    @Test
    void listsAndReadsTenants() throws Exception {
        TestTenant tenant = api.createTenant();

        api.call(HttpMethod.GET, TENANTS + "?size=1", token, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].slug").value(tenant.slug()))
                .andExpect(jsonPath("$.size").value(1));
        api.call(HttpMethod.GET, TENANTS + "/" + tenant.id(), token, null)
                .andExpect(jsonPath("$.slug").value(tenant.slug()));
        assertErrorBody(api.call(HttpMethod.GET, TENANTS + "?size=101", token, null),
                400, "VALIDATION_FAILED", TENANTS);
    }

    private ResultActions create(String slug) throws Exception {
        return api.call(HttpMethod.POST, TENANTS, token, tenantBody(slug, uniqueEmail("admin")));
    }

    private ResultActions retry(UUID id) throws Exception {
        return api.call(HttpMethod.POST, retryPath(id), token,
                Map.of("adminEmail", uniqueEmail("admin"), "initialPassword", PASSWORD));
    }

    private ResultActions patch(UUID id, Map<String, Object> body) throws Exception {
        return api.call(HttpMethod.PATCH, TENANTS + "/" + id, token, body);
    }

    private static String retryPath(UUID id) {
        return TENANTS + "/" + id + "/retry-provisioning";
    }

    private UUID idOf(String slug) {
        return jdbcTemplate.queryForObject("SELECT id FROM public.tenants WHERE slug = ?", UUID.class, slug);
    }

    private String statusOf(UUID id) {
        return jdbcTemplate.queryForObject("SELECT status FROM public.tenants WHERE id = ?", String.class, id);
    }

    private int userCount(UUID id) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM " + SchemaName.forTenant(id) + ".users", Integer.class);
    }

    private List<String> audit(UUID tenantId) {
        return jdbcTemplate.queryForList(
                "SELECT action FROM public.audit_log WHERE tenant_id = ? ORDER BY created_at", String.class, tenantId);
    }
}
