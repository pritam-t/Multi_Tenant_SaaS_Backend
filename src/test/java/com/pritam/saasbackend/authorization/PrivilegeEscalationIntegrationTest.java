package com.pritam.saasbackend.authorization;

import com.pritam.saasbackend.support.IntegrationTest;
import com.pritam.saasbackend.support.Parallel;
import com.pritam.saasbackend.support.TestApi;
import com.pritam.saasbackend.support.TestApi.TestTenant;
import com.pritam.saasbackend.support.TestApi.TestUser;
import com.pritam.saasbackend.support.web.ApiErrorAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.pritam.saasbackend.support.TestApi.PASSWORD;
import static com.pritam.saasbackend.support.TestApi.uniqueEmail;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.PATCH;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Users and roles inside a tenant: normal use, and every way we know to gain more than granted. */
@IntegrationTest
class PrivilegeEscalationIntegrationTest {

    @Autowired
    private TestApi api;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private TestTenant tenant;
    private String admin;
    private UUID adminId;

    @BeforeEach
    void createTenant() throws Exception {
        tenant = api.createTenant();
        admin = api.adminToken(tenant);
        adminId = api.userId(tenant, tenant.adminEmail());
    }

    // ---- normal use ----

    @Test
    void adminCreatesAUserWhoCanLogInButHasNoPermissions() throws Exception {
        String email = uniqueEmail("New.User");
        api.call(POST, "/t/users", admin, Map.of("email", email, "displayName", "New", "password", PASSWORD))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email.toLowerCase()))
                .andExpect(jsonPath("$.roles[0].name").value("TENANT_USER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        String token = api.accessToken(tenant, email);
        api.call(GET, "/t/me", token, null).andExpect(jsonPath("$.permissions").isEmpty());
        api.call(GET, "/t/users", token, null).andExpect(status().isForbidden());
        assertError(api.call(POST, "/t/users", admin, Map.of("email", email.toUpperCase(), "password", PASSWORD)),
                409, "EMAIL_TAKEN");
        assertThat(audit()).contains("USER_CREATED");
    }

    @Test
    void aUserCanHoldSeveralRolesAndGetsTheUnionOfTheirPermissions() throws Exception {
        TestUser user = api.userWith(tenant);
        UUID readers = createRole("READERS", "USER_READ");
        UUID auditors = createRole("AUDITORS", "ROLE_READ", "TENANT_READ");

        setRoles(admin, user.id(), readers, auditors).andExpect(status().isOk())
                .andExpect(jsonPath("$.roles.length()").value(2));

        String token = freshToken(user);
        api.call(GET, "/t/me", token, null).andExpect(jsonPath("$.permissions.length()").value(3));
        api.call(GET, "/t/users", token, null).andExpect(status().isOk());
        api.call(GET, "/t/roles", token, null).andExpect(status().isOk());
        assertThat(audit()).contains("ROLE_ASSIGNED", "ROLE_REVOKED", "ROLE_CREATED");
    }

    @Test
    void roleChangesTakeEffectOnTheNextRequest() throws Exception {
        TestUser user = api.userWith(tenant, "USER_READ");
        api.call(GET, "/t/users", user.token(), null).andExpect(status().isOk());
        String name = jdbcTemplate.queryForObject("SELECT name FROM " + tenant.schema() + ".roles WHERE id = ?",
                String.class, user.roleId());

        api.call(PUT, "/t/roles/" + user.roleId(), admin, role(name, "ROLE_READ")).andExpect(status().isOk());

        api.call(GET, "/t/users", user.token(), null).andExpect(status().isForbidden());
        api.call(GET, "/t/roles", user.token(), null).andExpect(status().isOk());
    }

    @Test
    void takingARoleAwayEndsTheOldAccessTokenAtOnce() throws Exception {
        TestUser user = api.userWith(tenant, "USER_READ");
        api.call(GET, "/t/users", user.token(), null).andExpect(status().isOk());

        setRoles(admin, user.id()).andExpect(status().isOk());

        assertError(api.call(GET, "/t/users", user.token(), null), 401, "INVALID_TOKEN");
    }

    @Test
    void disablingAndDeletingEndEveryLoginOfTheUser() throws Exception {
        String email = uniqueEmail("leaver");
        api.call(POST, "/t/users", admin, Map.of("email", email, "password", PASSWORD));
        UUID id = api.userId(tenant, email);
        JsonNode tokens = api.json(api.login(tenant.slug(), email, PASSWORD));
        String access = tokens.get("accessToken").asString();
        Map<String, Object> refresh = Map.of("refreshToken", tokens.get("refreshToken").asString());
        api.call(GET, "/t/me", access, null).andExpect(status().isOk());

        api.call(PATCH, "/t/users/" + id, admin, Map.of("status", "DISABLED")).andExpect(status().isOk());
        assertError(api.call(GET, "/t/me", access, null), 401, "INVALID_TOKEN");
        assertError(api.call(POST, "/auth/refresh", null, refresh), 401, "INVALID_REFRESH_TOKEN");

        // Enabling again must not bring old logins back to life.
        api.call(PATCH, "/t/users/" + id, admin, Map.of("status", "ACTIVE")).andExpect(status().isOk());
        assertError(api.call(POST, "/auth/refresh", null, refresh), 401, "INVALID_REFRESH_TOKEN");
        String second = api.accessToken(tenant, email);
        api.call(GET, "/t/me", second, null).andExpect(status().isOk());

        api.call(DELETE, "/t/users/" + id, admin, null).andExpect(status().isNoContent());
        assertError(api.call(GET, "/t/me", second, null), 401, "INVALID_TOKEN");
        assertThat(audit()).contains("USER_DISABLED", "USER_ENABLED", "USER_DELETED");
    }

    // ---- escalation ----

    @Test
    void nobodyCanAssignARoleWithMorePermissionsThanTheirOwn() throws Exception {
        TestUser helper = api.userWith(tenant, "ROLE_ASSIGN", "USER_READ");
        UUID adminRole = api.roleId(tenant, "TENANT_ADMIN");

        assertError(setRoles(helper.token(), helper.id(), helper.roleId(), adminRole), 403, "PRIVILEGE_ESCALATION");
        assertError(setRoles(helper.token(), api.userWith(tenant).id(), adminRole), 403, "PRIVILEGE_ESCALATION");

        UUID harmless = createRole("HARMLESS", "USER_READ");
        TestUser colleague = api.userWith(tenant);
        setRoles(helper.token(), colleague.id(), colleague.roleId(), harmless).andExpect(status().isOk());
    }

    @Test
    void nobodyCanTakeAwayARoleWithMorePermissionsThanTheirOwn() throws Exception {
        TestUser helper = api.userWith(tenant, "ROLE_ASSIGN");
        secondAdmin();

        assertError(setRoles(helper.token(), adminId), 403, "PRIVILEGE_ESCALATION");
    }

    @Test
    void nobodyCanAddPermissionsToTheirOwnRole() throws Exception {
        TestUser manager = api.userWith(tenant, "ROLE_MANAGE");

        assertError(api.call(PUT, "/t/roles/" + manager.roleId(), manager.token(),
                role("GROWN", "ROLE_MANAGE", "USER_DELETE")), 403, "PRIVILEGE_ESCALATION");
        assertError(api.call(POST, "/t/roles", manager.token(), role("NEW_ONE", "USER_DELETE")),
                403, "PRIVILEGE_ESCALATION");
        api.call(POST, "/t/roles", manager.token(), role("ALLOWED", "ROLE_MANAGE")).andExpect(status().isCreated());
    }

    @Test
    void nobodyCanWeakenOrDeleteAStrongerRole() throws Exception {
        TestUser manager = api.userWith(tenant, "ROLE_MANAGE");
        UUID stronger = createRole("STRONGER", "USER_DELETE");

        assertError(api.call(PUT, "/t/roles/" + stronger, manager.token(), role("STRONGER")),
                403, "PRIVILEGE_ESCALATION");
        assertError(api.call(DELETE, "/t/roles/" + stronger, manager.token(), null), 403, "PRIVILEGE_ESCALATION");
    }

    @Test
    void nobodyCanDisableOrDeleteAMorePowerfulUser() throws Exception {
        secondAdmin();
        TestUser helper = api.userWith(tenant, "USER_UPDATE", "USER_DELETE");

        assertError(api.call(DELETE, "/t/users/" + adminId, helper.token(), null), 403, "PRIVILEGE_ESCALATION");
        assertError(api.call(PATCH, "/t/users/" + adminId, helper.token(), Map.of("status", "DISABLED")),
                403, "PRIVILEGE_ESCALATION");
    }

    @Test
    void systemRolesCannotBeChangedOrImitated() throws Exception {
        for (String name : List.of("TENANT_ADMIN", "TENANT_USER")) {
            String path = "/t/roles/" + api.roleId(tenant, name);
            assertError(api.call(PUT, path, admin, role(name, "USER_READ")), 409, "SYSTEM_ROLE_IMMUTABLE");
            assertError(api.call(DELETE, path, admin, null), 409, "SYSTEM_ROLE_IMMUTABLE");
        }
        assertError(api.call(POST, "/t/roles", admin, role("TENANT_ADMIN")), 409, "ROLE_NAME_TAKEN");
        assertError(api.call(POST, "/t/roles", admin, role("Tenant_Admin")), 400, "VALIDATION_FAILED");
    }

    @Test
    void unknownPermissionsAndRolesInUseAreRejected() throws Exception {
        assertError(api.call(POST, "/t/roles", admin, role("STRANGE", "BECOME_ROOT")), 400, "UNKNOWN_PERMISSION");

        TestUser holder = api.userWith(tenant, "USER_READ");
        assertError(api.call(DELETE, "/t/roles/" + holder.roleId(), admin, null), 409, "ROLE_IN_USE");
        UUID unused = createRole("UNUSED");
        api.call(DELETE, "/t/roles/" + unused, admin, null).andExpect(status().isNoContent());
        assertThat(audit()).contains("ROLE_DELETED");
    }

    // ---- the last administrator ----

    @Test
    void nobodyCanDisableOrDeleteThemselves() throws Exception {
        secondAdmin();
        assertError(api.call(DELETE, "/t/users/" + adminId, admin, null), 409, "SELF_ACTION_FORBIDDEN");
        assertError(api.call(PATCH, "/t/users/" + adminId, admin, Map.of("status", "DISABLED")),
                409, "SELF_ACTION_FORBIDDEN");
    }

    @Test
    void theLastAdminCannotBeRemovedInAnyWayNotEvenByThePlatform() throws Exception {
        String platform = api.platformToken();
        String platformPath = "/platform/tenants/" + tenant.id() + "/users/" + adminId;

        assertError(setRoles(admin, adminId), 409, "LAST_TENANT_ADMIN");
        assertError(api.call(DELETE, platformPath, platform, null), 409, "LAST_TENANT_ADMIN");
        assertError(api.call(PATCH, platformPath, platform, Map.of("status", "DISABLED")), 409, "LAST_TENANT_ADMIN");

        // A disabled second admin does not count.
        TestUser second = secondAdmin();
        api.call(PATCH, "/t/users/" + second.id(), admin, Map.of("status", "DISABLED")).andExpect(status().isOk());
        assertError(setRoles(admin, adminId), 409, "LAST_TENANT_ADMIN");
    }

    @RepeatedTest(5)
    void twoAdminsRemovingEachOtherAtTheSameMomentLeaveOne() throws Exception {
        TestUser second = secondAdmin();

        List<Integer> statuses = Parallel.run(List.of(
                () -> setRoles(admin, second.id()).andReturn().getResponse().getStatus(),
                () -> setRoles(second.token(), adminId).andReturn().getResponse().getStatus()));

        // The loser is stopped by the last-admin rule, or already lost its token or its permission.
        assertThat(statuses).containsOnlyOnce(200);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM %1$s.user_roles ur JOIN %1$s.roles r ON r.id = ur.role_id
                WHERE r.name = 'TENANT_ADMIN'
                """.formatted(tenant.schema()), Integer.class)).isEqualTo(1);
    }

    // ---- other tenants ----

    @Test
    void usersAndRolesOfAnotherTenantDoNotExistForThisOne() throws Exception {
        TestTenant other = api.createTenant();
        UUID otherAdmin = api.userId(other, other.adminEmail());
        UUID otherRole = api.roleId(other, "TENANT_USER");

        assertError(api.call(GET, "/t/users/" + otherAdmin, admin, null), 404, "NOT_FOUND");
        assertError(api.call(DELETE, "/t/users/" + otherAdmin, admin, null), 404, "NOT_FOUND");
        assertError(api.call(PATCH, "/t/users/" + otherAdmin, admin, Map.of("status", "DISABLED")), 404, "NOT_FOUND");
        assertError(setRoles(admin, otherAdmin), 404, "NOT_FOUND");
        assertError(setRoles(admin, adminId, otherRole, api.roleId(tenant, "TENANT_ADMIN")), 404, "NOT_FOUND");
        assertError(api.call(PUT, "/t/roles/" + otherRole, admin, role("HIJACKED")), 404, "NOT_FOUND");
        api.call(GET, "/t/users", admin, null).andExpect(jsonPath("$.totalElements").value(1));
        api.call(GET, "/t/tenant", admin, null).andExpect(jsonPath("$.id").value(tenant.id().toString()));
    }

    @Test
    void superAdminManagesATenantExplicitlyAndEveryAccessIsAudited() throws Exception {
        String platform = api.platformToken();
        String base = "/platform/tenants/" + tenant.id();
        jdbcTemplate.update("UPDATE public.tenants SET status = 'SUSPENDED' WHERE id = ?", tenant.id());

        api.call(GET, base + "/users", platform, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].email").value(tenant.adminEmail()));
        JsonNode user = api.json(api.call(POST, base + "/users", platform,
                Map.of("email", uniqueEmail("support"), "password", PASSWORD)).andExpect(status().isCreated()));
        api.call(PUT, base + "/users/" + user.get("id").asString() + "/roles", platform,
                Map.of("roleIds", List.of(api.roleId(tenant, "TENANT_ADMIN")))).andExpect(status().isOk());
        api.call(DELETE, base + "/users/" + user.get("id").asString(), platform, null)
                .andExpect(status().isNoContent());

        assertThat(jdbcTemplate.queryForList("""
                SELECT action FROM public.audit_log
                WHERE tenant_id = ? AND actor_type = 'PLATFORM_USER' AND action <> 'TENANT_CREATED' ORDER BY created_at
                """, String.class, tenant.id())).containsExactlyInAnyOrder(
                "CROSS_TENANT_ACCESS", "USER_CREATED", "ROLE_ASSIGNED", "ROLE_REVOKED", "USER_DELETED");

        UUID unknown = UUID.randomUUID();
        assertError(api.call(GET, "/platform/tenants/" + unknown + "/users", platform, null), 404, "NOT_FOUND");
    }

    private TestUser secondAdmin() throws Exception {
        TestUser user = api.userWith(tenant);
        setRoles(admin, user.id(), api.roleId(tenant, "TENANT_ADMIN")).andExpect(status().isOk());
        return new TestUser(user.id(), user.roleId(), user.email(), freshToken(user));
    }

    /** As after a refresh: the role change invalidated the token issued before it. */
    private String freshToken(TestUser user) {
        return api.freshToken(tenant, user.id());
    }

    private UUID createRole(String name, String... permissions) throws Exception {
        return UUID.fromString(api.json(api.call(POST, "/t/roles", admin, role(name, permissions))
                .andExpect(status().isCreated())).get("id").asString());
    }

    private ResultActions setRoles(String token, UUID userId, UUID... roleIds) throws Exception {
        return api.call(PUT, "/t/users/" + userId + "/roles", token, Map.of("roleIds", List.of(roleIds)));
    }

    private static Map<String, Object> role(String name, String... permissions) {
        return Map.of("name", name, "permissions", List.of(permissions));
    }

    private static void assertError(ResultActions result, int status, String code) throws Exception {
        ApiErrorAssertions.assertErrorBody(
                result, status, code, result.andReturn().getRequest().getRequestURI());
    }

    private List<String> audit() {
        return jdbcTemplate.queryForList(
                "SELECT action FROM public.audit_log WHERE tenant_id = ?", String.class, tenant.id());
    }
}
