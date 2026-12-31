package com.pritam.saasbackend.authorization;

import com.pritam.saasbackend.support.IntegrationTest;
import com.pritam.saasbackend.support.TestApi;
import com.pritam.saasbackend.support.TestApi.TestTenant;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static com.pritam.saasbackend.support.TestApi.PASSWORD;
import static com.pritam.saasbackend.support.TestApi.uniqueEmail;
import static com.pritam.saasbackend.support.TestApi.uniqueSlug;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.PATCH;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

/**
 * The permission matrix of spec 12.1, for every endpoint and every kind of caller, with real tokens
 * through the real filter chains. {@link #theMatrixCoversEveryEndpoint} fails when an endpoint is
 * added without a row here, so the matrix cannot fall behind the code.
 */
@IntegrationTest
class PermissionMatrixIntegrationTest {

    private static final Set<String> ALL_PERMISSIONS = Set.of("USER_READ", "USER_CREATE", "USER_UPDATE",
            "USER_DELETE", "ROLE_READ", "ROLE_MANAGE", "ROLE_ASSIGN", "TENANT_READ");

    /** Any logged-in tenant user; the endpoint only ever touches the caller's own account. */
    private static final String OWN_ACCOUNT = "OWN_ACCOUNT";
    private static final String SUPER_ADMIN = "SUPER_ADMIN";
    private static final String PUBLIC = "PUBLIC";

    /** @param body valid, so that a rejection can only be about authorization */
    private record Endpoint(HttpMethod method, String path, String needs, Object body) {

        String key() {
            return method + " " + path;
        }

        /** Ids that exist nowhere: an allowed call answers 404 and changes nothing. */
        String url(UUID tenantId) {
            return path.replace("{tenantId}", tenantId.toString())
                    .replaceAll("\\{\\w+}", UUID.randomUUID().toString());
        }
    }

    private static final Map<String, Object> USER = Map.of("email", "matrix@example.com", "password", PASSWORD);
    private static final Map<String, Object> ROLE = Map.of("name", "MATRIX_ROLE", "permissions", List.of());
    private static final Map<String, Object> STATUS = Map.of("status", "DISABLED");
    private static final Map<String, Object> ROLES = Map.of("roleIds", List.of());
    private static final Map<String, Object> REFRESH = Map.of("refreshToken", "unknown");
    private static final Map<String, Object> LOGIN = Map.of("email", "x@example.com", "password", PASSWORD);

    private static final List<Endpoint> MATRIX = List.of(
            new Endpoint(POST, "/platform/auth/login", PUBLIC, LOGIN),
            new Endpoint(POST, "/t/{tenantSlug}/auth/login", PUBLIC, LOGIN),
            new Endpoint(POST, "/auth/refresh", PUBLIC, REFRESH),

            new Endpoint(GET, "/t/me", OWN_ACCOUNT, null),
            new Endpoint(PUT, "/t/me", OWN_ACCOUNT, Map.of("displayName", "Me")),
            new Endpoint(PUT, "/t/me/password", OWN_ACCOUNT,
                    Map.of("currentPassword", "wrong-password", "newPassword", PASSWORD)),
            new Endpoint(POST, "/t/auth/logout", OWN_ACCOUNT, REFRESH),

            new Endpoint(GET, "/t/users", "USER_READ", null),
            new Endpoint(GET, "/t/users/{userId}", "USER_READ", null),
            new Endpoint(POST, "/t/users", "USER_CREATE", USER),
            new Endpoint(PATCH, "/t/users/{userId}", "USER_UPDATE", STATUS),
            new Endpoint(DELETE, "/t/users/{userId}", "USER_DELETE", null),
            new Endpoint(PUT, "/t/users/{userId}/roles", "ROLE_ASSIGN", ROLES),
            new Endpoint(GET, "/t/roles", "ROLE_READ", null),
            new Endpoint(GET, "/t/permissions", "ROLE_READ", null),
            new Endpoint(POST, "/t/roles", "ROLE_MANAGE", ROLE),
            new Endpoint(PUT, "/t/roles/{roleId}", "ROLE_MANAGE", ROLE),
            new Endpoint(DELETE, "/t/roles/{roleId}", "ROLE_MANAGE", null),
            new Endpoint(GET, "/t/tenant", "TENANT_READ", null),

            new Endpoint(POST, "/platform/auth/logout", SUPER_ADMIN, REFRESH),
            new Endpoint(GET, "/platform/permissions", SUPER_ADMIN, null),
            new Endpoint(GET, "/platform/audit", SUPER_ADMIN, null),
            new Endpoint(GET, "/platform/tenants", SUPER_ADMIN, null),
            new Endpoint(POST, "/platform/tenants", SUPER_ADMIN, null),
            new Endpoint(GET, "/platform/tenants/{tenantId}", SUPER_ADMIN, null),
            new Endpoint(PATCH, "/platform/tenants/{tenantId}", SUPER_ADMIN, Map.of("name", "Renamed")),
            new Endpoint(POST, "/platform/tenants/{tenantId}/retry-provisioning", SUPER_ADMIN,
                    Map.of("adminEmail", "x@example.com", "initialPassword", PASSWORD)),
            new Endpoint(GET, "/platform/tenants/{tenantId}/users", SUPER_ADMIN, null),
            new Endpoint(GET, "/platform/tenants/{tenantId}/users/{userId}", SUPER_ADMIN, null),
            new Endpoint(POST, "/platform/tenants/{tenantId}/users", SUPER_ADMIN, USER),
            new Endpoint(PATCH, "/platform/tenants/{tenantId}/users/{userId}", SUPER_ADMIN, STATUS),
            new Endpoint(PUT, "/platform/tenants/{tenantId}/users/{userId}/roles", SUPER_ADMIN, ROLES),
            new Endpoint(DELETE, "/platform/tenants/{tenantId}/users/{userId}", SUPER_ADMIN, null),
            new Endpoint(GET, "/platform/tenants/{tenantId}/roles", SUPER_ADMIN, null),
            new Endpoint(POST, "/platform/tenants/{tenantId}/roles", SUPER_ADMIN, ROLE),
            new Endpoint(PUT, "/platform/tenants/{tenantId}/roles/{roleId}", SUPER_ADMIN, ROLE),
            new Endpoint(DELETE, "/platform/tenants/{tenantId}/roles/{roleId}", SUPER_ADMIN, null)
    );

    @Autowired
    private TestApi api;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @TestFactory
    Stream<DynamicTest> everyEndpointForEveryCaller() throws Exception {
        TestTenant tenant = api.createTenant();
        String superAdmin = api.platformToken();
        String tenantAdmin = api.adminToken(tenant);
        String tenantUser = tokenOfPlainUser(tenant);

        return MATRIX.stream().map(endpoint -> DynamicTest.dynamicTest(endpoint.key(), () -> {
            switch (endpoint.needs()) {
                case PUBLIC -> assertThat(status(endpoint, tenant, null)).as("anonymous")
                        .isEqualTo(401); // the credentials in the body are wrong; checked below
                case OWN_ACCOUNT -> {
                    denied(endpoint, tenant, null, 401);
                    denied(endpoint, tenant, superAdmin, 401);
                    // A fresh user, because a wrong current password also answers 401.
                    if (!endpoint.path().endsWith("/password")) {
                        allowed(endpoint, tenant, tenantUser);
                        allowed(endpoint, tenant, tenantAdmin);
                    }
                }
                case SUPER_ADMIN -> {
                    denied(endpoint, tenant, null, 401);
                    denied(endpoint, tenant, tenantUser, 401);
                    denied(endpoint, tenant, tenantAdmin, 401);
                    allowed(endpoint, tenant, superAdmin);
                }
                default -> {
                    String[] allButThisOne = ALL_PERMISSIONS.stream()
                            .filter(permission -> !permission.equals(endpoint.needs())).toArray(String[]::new);
                    denied(endpoint, tenant, null, 401);
                    denied(endpoint, tenant, superAdmin, 401);
                    denied(endpoint, tenant, tenantUser, 403);
                    denied(endpoint, tenant, api.userWith(tenant, allButThisOne).token(), 403);
                    allowed(endpoint, tenant, api.userWith(tenant, endpoint.needs()).token());
                    allowed(endpoint, tenant, tenantAdmin);
                }
            }
        }));
    }

    @Test
    void theMatrixCoversEveryEndpoint() {
        assertThat(MATRIX).extracting(Endpoint::key)
                .containsExactlyInAnyOrderElementsOf(applicationEndpoints().keySet());
    }

    @Test
    void theMatrixMatchesTheAnnotations() {
        Map<String, HandlerMethod> endpoints = applicationEndpoints();
        for (Endpoint endpoint : MATRIX) {
            String expected = ALL_PERMISSIONS.contains(endpoint.needs()) ? endpoint.needs() : null;
            assertThat(authority(endpoints.get(endpoint.key()))).as(endpoint.key()).isEqualTo(expected);
        }
    }

    @Test
    void permissionsInTheCodeAndInTheDatabaseAreTheSame() {
        Set<String> used = new TreeSet<>();
        applicationEndpoints().values().forEach(handler -> {
            if (authority(handler) != null) {
                used.add(authority(handler));
            }
        });

        assertThat(jdbcTemplate.queryForList(
                "SELECT code FROM public.permissions WHERE code NOT LIKE 'TEST!_%' ESCAPE '!'", String.class))
                .containsExactlyInAnyOrderElementsOf(used)
                .containsExactlyInAnyOrderElementsOf(ALL_PERMISSIONS);
    }

    private String tokenOfPlainUser(TestTenant tenant) throws Exception {
        String email = uniqueEmail("plain");
        assertThat(api.call(POST, "/t/users", api.adminToken(tenant), Map.of("email", email, "password", PASSWORD))
                .andReturn().getResponse().getStatus()).isEqualTo(201);
        return api.accessToken(tenant, email);
    }

    private void denied(Endpoint endpoint, TestTenant tenant, String token, int expected) throws Exception {
        assertThat(status(endpoint, tenant, token)).as("denied: " + endpoint.key()).isEqualTo(expected);
    }

    private void allowed(Endpoint endpoint, TestTenant tenant, String token) throws Exception {
        assertThat(status(endpoint, tenant, token)).as("allowed: " + endpoint.key())
                .isNotIn(401, 403).isLessThan(500);
    }

    private int status(Endpoint endpoint, TestTenant tenant, String token) throws Exception {
        Object body = endpoint.key().equals("POST /platform/tenants")
                ? TestApi.tenantBody(uniqueSlug(), uniqueEmail("admin")) : endpoint.body();
        String url = endpoint.url(tenant.id());
        return api.call(endpoint.method(), url, token, body).andReturn().getResponse().getStatus();
    }

    /** "METHOD /path" to handler, for the application's own controllers. */
    private Map<String, HandlerMethod> applicationEndpoints() {
        Map<String, HandlerMethod> endpoints = new TreeMap<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : handlerMapping.getHandlerMethods().entrySet()) {
            String controller = entry.getValue().getBeanType().getName();
            if (controller.startsWith("com.pritam.") && !controller.contains(".support.")) {
                String method = entry.getKey().getMethodsCondition().getMethods().iterator().next().name();
                String path = entry.getKey().getPatternValues().iterator().next();
                endpoints.put(method + " " + path, entry.getValue());
            }
        }
        return endpoints;
    }

    private static String authority(HandlerMethod handler) {
        PreAuthorize annotation = handler.getMethodAnnotation(PreAuthorize.class);
        if (annotation == null) {
            return null;
        }
        Matcher matcher = Pattern.compile("hasAuthority\\('(\\w+)'\\)").matcher(annotation.value());
        assertThat(matcher.matches()).as(annotation.value()).isTrue();
        return matcher.group(1);
    }
}
