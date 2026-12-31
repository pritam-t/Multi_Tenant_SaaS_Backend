package com.pritam.saasbackend.ratelimit;

import com.pritam.saasbackend.support.IntegrationTest;
import com.pritam.saasbackend.support.TestApi;
import com.pritam.saasbackend.support.TestApi.TestTenant;
import com.pritam.saasbackend.support.TestApi.TestUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;

import static com.pritam.saasbackend.support.TestApi.PASSWORD;
import static com.pritam.saasbackend.support.TestApi.uniqueEmail;
import static com.pritam.saasbackend.support.web.ApiErrorAssertions.assertErrorBody;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The tenant budget is enforced on real requests, and only accepted requests count. */
@IntegrationTest
class TenantRateLimitIntegrationTest {

    @Autowired
    private TestApi api;

    @Autowired
    private TenantRateLimiter limiter;

    @Autowired
    private TenantRateLimitProperties properties;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private TestTenant tenant;
    private String admin;

    @BeforeEach
    void createTenant() throws Exception {
        tenant = api.createTenant();
        admin = api.adminToken(tenant);
    }

    @Test
    void aTenantOverItsBudgetIsRefusedForAllItsUsers() throws Exception {
        TestUser colleague = api.userWith(tenant, "USER_READ");
        leaveBudget(0);

        assertLimited(admin, "/t/me");
        assertLimited(colleague.token(), "/t/users");
    }

    @Test
    void aRefusedRequestHasNoEffect() throws Exception {
        String email = uniqueEmail("late");
        leaveBudget(0);

        assertErrorBody(api.call(POST, "/t/users", admin, Map.of("email", email, "password", PASSWORD)),
                429, "RATE_LIMITED", "/t/users");

        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM " + tenant.schema() + ".users WHERE email = ?", Integer.class, email)).isZero();
    }

    @Test
    void otherTenantsAndThePlatformAreNotAffected() throws Exception {
        TestTenant other = api.createTenant();
        String otherAdmin = api.adminToken(other);
        leaveBudget(0);

        assertLimited(admin, "/t/me");
        api.call(GET, "/t/me", otherAdmin, null).andExpect(status().isOk());
        // A platform administrator can still step in, and the tenant's users can still log in.
        api.call(GET, "/platform/tenants/" + tenant.id() + "/users", api.platformToken(), null)
                .andExpect(status().isOk());
        api.login(tenant.slug(), tenant.adminEmail(), PASSWORD).andExpect(status().isOk());
    }

    @Test
    void requestsWithoutAnAcceptedTokenNeverUseTheBudget() throws Exception {
        TestUser disabled = api.userWith(tenant);
        TestUser revoked = api.userWith(tenant);
        jdbcTemplate.update("UPDATE " + tenant.schema() + ".users SET status = 'DISABLED' WHERE id = ?", disabled.id());
        jdbcTemplate.update("UPDATE " + tenant.schema() + ".users SET tokens_valid_after = now() + interval '1 hour' "
                + "WHERE id = ?", revoked.id());
        String forged = admin.substring(0, admin.lastIndexOf('.') + 1) + "c2lnbmF0dXJl";
        leaveBudget(1);

        for (String token : new String[]{null, forged, disabled.token(), revoked.token()}) {
            for (int i = 0; i < 3; i++) {
                api.call(GET, "/t/me", token, null).andExpect(status().isUnauthorized());
            }
        }

        api.call(GET, "/t/me", admin, null).andExpect(status().isOk());
        assertLimited(admin, "/t/me");
    }

    /** Uses up the tenant's budget except for this many requests. */
    private void leaveBudget(int remaining) {
        for (int i = 0; i < properties.requests() - remaining; i++) {
            limiter.check(tenant.id());
        }
    }

    private void assertLimited(String token, String path) throws Exception {
        assertErrorBody(api.call(GET, path, token, null), 429, "RATE_LIMITED", path)
                .andExpect(header().string("Retry-After", matchesPattern("[1-9]\\d*")));
    }
}
