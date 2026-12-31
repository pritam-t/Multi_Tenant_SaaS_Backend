package com.pritam.saasbackend.support;

import com.pritam.saasbackend.platformuser.application.PlatformUserService;
import com.pritam.saasbackend.security.jwt.JwtService;
import com.pritam.saasbackend.tenant.context.TenantContext;
import com.pritam.saasbackend.tenant.domain.SchemaName;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Drives the application through HTTP and the real filter chains, like a client would. */
@TestComponent
public class TestApi {

    public static final String PASSWORD = "correct-horse-battery";

    /** A provisioned tenant and its first administrator. */
    public record TestTenant(UUID id, String slug, String schema, String adminEmail) {

        public TenantContext.Tenant context() {
            return new TenantContext.Tenant(id, schema);
        }
    }

    private final MockMvc mockMvc;
    private final JsonMapper jsonMapper;
    private final PlatformUserService platformUserService;
    private final JwtService jwtService;
    private final JdbcTemplate jdbcTemplate;

    public TestApi(
            MockMvc mockMvc, JsonMapper jsonMapper, PlatformUserService platformUserService,
            JwtService jwtService, JdbcTemplate jdbcTemplate
    ) {
        this.mockMvc = mockMvc;
        this.jsonMapper = jsonMapper;
        this.platformUserService = platformUserService;
        this.jwtService = jwtService;
        this.jdbcTemplate = jdbcTemplate;
    }

    /** Access token of a new SUPER_ADMIN. */
    public String platformToken() {
        return jwtService.issuePlatformAccessToken(
                platformUserService.createUser(uniqueEmail("root"), PASSWORD).getId());
    }

    public TestTenant createTenant() throws Exception {
        String slug = uniqueSlug();
        String adminEmail = uniqueEmail("admin");
        JsonNode created = json(call(HttpMethod.POST, "/platform/tenants", platformToken(),
                tenantBody(slug, adminEmail)).andExpect(status().isCreated()));
        UUID id = UUID.fromString(created.get("id").asString());
        return new TestTenant(id, slug, SchemaName.forTenant(id), adminEmail);
    }

    public ResultActions login(String slug, String email, String password) throws Exception {
        return call(HttpMethod.POST, "/t/" + slug + "/auth/login", null, Map.of("email", email, "password", password));
    }

    /** Access token of the tenant's first administrator, from a real login. */
    public String adminToken(TestTenant tenant) throws Exception {
        return accessToken(tenant, tenant.adminEmail());
    }

    public String accessToken(TestTenant tenant, String email) throws Exception {
        return json(login(tenant.slug(), email, PASSWORD).andExpect(status().isOk())).get("accessToken").asString();
    }

    /** A tenant user written straight into the tenant's schema, with a role holding exactly these permissions. */
    public record TestUser(UUID id, UUID roleId, String email, String token) {
    }

    public TestUser userWith(TestTenant tenant, String... permissions) {
        UUID userId = UUID.randomUUID();
        UUID roleId = UUID.randomUUID();
        String email = uniqueEmail("user");
        jdbcTemplate.update("INSERT INTO " + tenant.schema() + ".roles (id, name) VALUES (?, ?)",
                roleId, "ROLE_" + roleId.toString().replace("-", "").toUpperCase());
        for (String permission : permissions) {
            jdbcTemplate.update("INSERT INTO " + tenant.schema() + ".role_permissions VALUES (?, ?)",
                    roleId, permission);
        }
        jdbcTemplate.update("INSERT INTO " + tenant.schema() + ".users (id, email, password_hash, status) "
                + "VALUES (?, ?, 'unused', 'ACTIVE')", userId, email);
        jdbcTemplate.update("INSERT INTO " + tenant.schema() + ".user_roles VALUES (?, ?)", userId, roleId);
        return new TestUser(userId, roleId, email, jwtService.issueTenantAccessToken(userId, tenant.id()));
    }

    /** A token issued now, as a refresh would return it. */
    public String freshToken(TestTenant tenant, UUID userId) {
        return jwtService.issueTenantAccessToken(userId, tenant.id(), jdbcTemplate.queryForObject(
                "SELECT tokens_valid_after FROM " + tenant.schema() + ".users WHERE id = ?",
                OffsetDateTime.class, userId));
    }

    public UUID roleId(TestTenant tenant, String name) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM " + tenant.schema() + ".roles WHERE name = ?", UUID.class, name);
    }

    public UUID userId(TestTenant tenant, String email) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM " + tenant.schema() + ".users WHERE email = ?", UUID.class, email);
    }

    public static Map<String, Object> tenantBody(String slug, String adminEmail) {
        return Map.of("name", "Company " + slug, "slug", slug,
                "adminEmail", adminEmail, "initialPassword", PASSWORD);
    }

    /** @param token access token, or null for an anonymous call; @param body object, raw string, or null */
    public ResultActions call(HttpMethod method, String path, String token, Object body) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, path);
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON)
                    .content(body instanceof String raw ? raw : jsonMapper.writeValueAsString(body));
        }
        return mockMvc.perform(builder);
    }

    public JsonNode json(ResultActions result) throws Exception {
        return jsonMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    public static String uniqueSlug() {
        return "acme-" + UUID.randomUUID().toString().substring(0, 13);
    }

    public static String uniqueEmail(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@example.com";
    }
}
