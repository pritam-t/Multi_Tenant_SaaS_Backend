package com.pritam.saasbackend.ratelimit;

import com.pritam.saasbackend.support.IntegrationTest;
import com.pritam.saasbackend.support.TestApi;
import com.pritam.saasbackend.support.TestApi.TestTenant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Map;

import static com.pritam.saasbackend.support.TestApi.PASSWORD;
import static com.pritam.saasbackend.support.TestApi.uniqueEmail;
import static com.pritam.saasbackend.support.web.ApiErrorAssertions.assertErrorBody;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The limits are wired into the endpoints. The test profile allows 8 attempts per account. */
@IntegrationTest
class LoginRateLimitIntegrationTest {

    private static final int PER_ACCOUNT = 8;

    @Autowired
    private TestApi api;

    @Test
    void platformLoginIsLimitedPerAccount() throws Exception {
        Map<String, Object> body = Map.of("email", uniqueEmail("guess"), "password", "wrong-password");
        for (int i = 0; i < PER_ACCOUNT; i++) {
            api.call(POST, "/platform/auth/login", null, body).andExpect(status().isUnauthorized());
        }
        assertLimited(api.call(POST, "/platform/auth/login", null, body), "/platform/auth/login");
    }

    @Test
    void tenantLoginIsLimitedPerAccountOfThatTenantOnly() throws Exception {
        TestTenant tenant = api.createTenant();
        TestTenant other = api.createTenant();
        for (int i = 0; i < PER_ACCOUNT; i++) {
            api.login(tenant.slug(), tenant.adminEmail(), "wrong-password").andExpect(status().isUnauthorized());
        }
        // Also with the right password now: otherwise a 200 would confirm a lucky guess.
        assertLimited(api.login(tenant.slug(), tenant.adminEmail().toUpperCase(), PASSWORD),
                "/t/" + tenant.slug() + "/auth/login");
        api.login(other.slug(), tenant.adminEmail(), "wrong-password").andExpect(status().isUnauthorized());
    }

    @Test
    void guessingTheCurrentPasswordIsLimitedToo() throws Exception {
        TestTenant tenant = api.createTenant();
        String token = api.adminToken(tenant);
        Map<String, Object> body = Map.of("currentPassword", "wrong-password", "newPassword", PASSWORD);
        for (int i = 0; i < PER_ACCOUNT; i++) {
            api.call(PUT, "/t/me/password", token, body).andExpect(status().isUnauthorized());
        }
        assertLimited(api.call(PUT, "/t/me/password", token, body), "/t/me/password");
    }

    private static void assertLimited(ResultActions result, String path) throws Exception {
        assertErrorBody(result, 429, "RATE_LIMITED", path)
                .andExpect(header().string("Retry-After", matchesPattern("[1-9]\\d*")));
    }
}
