package com.pritam.saasbackend.observability;

import com.pritam.saasbackend.support.IntegrationTest;
import com.pritam.saasbackend.support.TestApi;
import com.pritam.saasbackend.support.TestApi.TestTenant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import static com.pritam.saasbackend.support.web.ApiErrorAssertions.assertErrorBody;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class ActuatorIntegrationTest {

    @Autowired
    private TestApi api;

    @Test
    void healthIsPublicButShowsNoDetails() throws Exception {
        get("/actuator/health", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
        get("/actuator/health/readiness", null).andExpect(status().isOk());
    }

    @Test
    void metricsAreForSuperAdminsOnly() throws Exception {
        TestTenant tenant = api.createTenant();

        assertErrorBody(get("/actuator/metrics", null), 401, "AUTHENTICATION_REQUIRED", "/actuator/metrics");
        assertErrorBody(get("/actuator/metrics", api.adminToken(tenant)), 401, "INVALID_TOKEN", "/actuator/metrics");
        get("/actuator/metrics", api.platformToken()).andExpect(status().isOk());
    }

    @Test
    void customMetricsCountTenantsAndAuditEvents() throws Exception {
        api.createTenant();
        String token = api.platformToken();

        get("/actuator/metrics/tenants.active", token)
                .andExpect(jsonPath("$.measurements[0].value").value(greaterThanOrEqualTo(1.0)));
        get("/actuator/metrics/audit.events?tag=action:TENANT_CREATED", token)
                .andExpect(jsonPath("$.measurements[0].value").value(greaterThanOrEqualTo(1.0)));
    }

    @Test
    void otherActuatorEndpointsAreNotExposed() throws Exception {
        for (String endpoint : new String[]{"env", "beans", "heapdump", "loggers", "shutdown"}) {
            get("/actuator/" + endpoint, api.platformToken()).andExpect(status().isNotFound());
        }
    }

    private ResultActions get(String path, String token) throws Exception {
        return api.call(GET, path, token, null);
    }
}
