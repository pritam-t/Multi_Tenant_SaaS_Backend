package com.pritam.saasbackend.isolation;

import com.pritam.saasbackend.security.jwt.JwtService;
import com.pritam.saasbackend.support.Parallel;
import com.pritam.saasbackend.support.SmallPoolIntegrationTest;
import com.pritam.saasbackend.support.TestApi;
import com.pritam.saasbackend.support.TestApi.TestTenant;
import com.pritam.saasbackend.tenant.context.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The central claim of the project: one tenant never sees another tenant's data.
 * <p>
 * The setup is the worst case on purpose. Both tenants contain a user with the <b>same id</b>, so
 * any mix-up of connection, cache or context returns a plausible but wrong row instead of a 404,
 * and all requests compete for <b>two</b> connections, so each one is reused across tenants constantly.
 */
@SmallPoolIntegrationTest
class TenantIsolationIntegrationTest {

    private static final int THREADS = 8;
    /** 640 requests in total: 480 from the two tenants, and every fourth one without a token. */
    private static final int REQUESTS_PER_THREAD = 80;

    @Autowired
    private TestApi api;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final UUID sharedUserId = UUID.randomUUID();
    private Side a;
    private Side b;

    /** One tenant, its copy of the shared user, and that user's token. */
    private record Side(TestTenant tenant, String email, String token) {
    }

    @BeforeEach
    void createTwoTenantsWithTheSameUserId() throws Exception {
        a = side("a");
        b = side("b");
    }

    private Side side(String name) throws Exception {
        TestTenant tenant = api.createTenant();
        String email = name + "@example.com";
        jdbcTemplate.update("INSERT INTO " + tenant.schema() + ".users (id, email, password_hash, status) "
                + "VALUES (?, ?, 'unused', 'ACTIVE')", sharedUserId, email);
        return new Side(tenant, email, jwtService.issueTenantAccessToken(sharedUserId, tenant.id()));
    }

    @Test
    void parallelRequestsOnTwoConnectionsNeverMixTenants() throws Exception {
        List<Callable<List<String>>> workers = new ArrayList<>();
        for (int worker = 0; worker < THREADS; worker++) {
            int offset = worker;
            workers.add(() -> {
                List<String> problems = new ArrayList<>();
                for (int i = 0; i < REQUESTS_PER_THREAD; i++) {
                    // Every thread switches tenant on every request.
                    Side side = (i + offset) % 2 == 0 ? a : b;
                    switch (i % 4) {
                        case 0 -> expect(problems, side, me(side));
                        case 1 -> expect(problems, side, api.call(HttpMethod.PUT, "/t/me", side.token(),
                                Map.of("displayName", side.email())));
                        // Requests that fail or have no tenant must not disturb the others.
                        case 2 -> expectStatus(problems, 400, api.call(HttpMethod.PUT, "/t/me", side.token(), "{}"));
                        default -> expectStatus(problems, 401, api.call(HttpMethod.GET, "/t/me", null, null));
                    }
                }
                return problems;
            });
        }

        assertThat(Parallel.run(workers).stream().flatMap(List::stream).toList()).isEmpty();
        assertThat(displayName(a)).isEqualTo(a.email());
        assertThat(displayName(b)).isEqualTo(b.email());
    }

    @Test
    void theTenantCannotBeChangedByAnythingInTheRequest() throws Exception {
        mockMvc.perform(get("/t/me")
                        .queryParam("tenant", b.tenant().slug())
                        .queryParam("tenantId", b.tenant().id().toString())
                        .queryParam("schema", b.tenant().schema())
                        .header("X-Tenant-ID", b.tenant().id())
                        .header("X-Tenant", b.tenant().slug())
                        .header("Host", b.tenant().slug() + ".example.com")
                        .header("Authorization", "Bearer " + a.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(a.email()));
    }

    @Test
    void aUserOfOneTenantDoesNotExistInAnother() throws Exception {
        UUID onlyInA = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO " + a.tenant().schema() + ".users (id, email, password_hash, status) "
                + "VALUES (?, 'only-a@example.com', 'unused', 'ACTIVE')", onlyInA);

        api.call(HttpMethod.GET, "/t/me", jwtService.issueTenantAccessToken(onlyInA, a.tenant().id()), null)
                .andExpect(status().isOk());
        api.call(HttpMethod.GET, "/t/me", jwtService.issueTenantAccessToken(onlyInA, b.tenant().id()), null)
                .andExpect(status().isUnauthorized());
    }

    @Test
    void disablingTheUserInOneTenantDoesNotAffectTheOther() throws Exception {
        jdbcTemplate.update("UPDATE " + a.tenant().schema() + ".users SET status = 'DISABLED' WHERE id = ?",
                sharedUserId);

        me(a).andExpect(status().isUnauthorized());
        me(b).andExpect(status().isOk());
    }

    @Test
    void theContextIsClearedAfterEveryRequestAlsoAfterAFailedOne() throws Exception {
        // MockMvc runs the request on this thread, so a leftover would be visible here.
        me(a).andExpect(status().isOk());
        assertThat(TenantContext.current()).isEmpty();

        api.call(HttpMethod.PUT, "/t/me", a.token(), "{not json").andExpect(status().isBadRequest());
        assertThat(TenantContext.current()).isEmpty();

        api.login(a.tenant().slug(), a.email(), "wrong-password").andExpect(status().isUnauthorized());
        assertThat(TenantContext.current()).isEmpty();
    }

    private ResultActions me(Side side) throws Exception {
        return api.call(HttpMethod.GET, "/t/me", side.token(), null);
    }

    private void expect(List<String> problems, Side side, ResultActions result) throws Exception {
        int status = result.andReturn().getResponse().getStatus();
        JsonNode body = api.json(result);
        if (status != 200 || !body.get("email").asString().equals(side.email())) {
            problems.add("expected " + side.email() + " but got " + status + " " + body);
        }
    }

    private static void expectStatus(List<String> problems, int expected, ResultActions result) {
        int status = result.andReturn().getResponse().getStatus();
        if (status != expected) {
            problems.add("expected " + expected + " but got " + status);
        }
    }

    private String displayName(Side side) {
        return jdbcTemplate.queryForObject("SELECT display_name FROM " + side.tenant().schema()
                + ".users WHERE id = ?", String.class, sharedUserId);
    }
}
