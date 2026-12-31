package com.pritam.saasbackend.audit.api;

import com.pritam.saasbackend.support.IntegrationTest;
import com.pritam.saasbackend.support.TestApi;
import com.pritam.saasbackend.support.TestApi.TestTenant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

import static com.pritam.saasbackend.support.web.ApiErrorAssertions.assertErrorBody;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.PATCH;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class PlatformAuditIntegrationTest {

    @Autowired
    private TestApi api;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String token;
    private TestTenant tenant;

    @BeforeEach
    void createSomeHistory() throws Exception {
        token = api.platformToken();
        tenant = api.createTenant();
        api.call(PATCH, "/platform/tenants/" + tenant.id(), token, Map.of("status", "SUSPENDED"))
                .andExpect(status().isOk());
    }

    @Test
    void listsNewestFirstFilteredByTenant() throws Exception {
        audit("tenantId=" + tenant.id()).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items[0].action").value("TENANT_SUSPENDED"))
                .andExpect(jsonPath("$.items[0].actorType").value("PLATFORM_USER"))
                .andExpect(jsonPath("$.items[0].ip").value("127.0.0.1"))
                .andExpect(jsonPath("$.items[1].action").value("TENANT_CREATED"))
                .andExpect(jsonPath("$.items[1].details.slug").value(tenant.slug()));
    }

    @Test
    void filtersByActionAndPages() throws Exception {
        audit("tenantId=" + tenant.id() + "&action=TENANT_CREATED")
                .andExpect(jsonPath("$.totalElements").value(1));
        audit("tenantId=" + tenant.id() + "&size=1&page=1")
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].action").value("TENANT_CREATED"))
                .andExpect(jsonPath("$.totalPages").value(2));
    }

    @Test
    void filtersByTimeWithExclusiveEnd() throws Exception {
        OffsetDateTime suspendedAt = jdbcTemplate.queryForObject("""
                SELECT created_at FROM public.audit_log WHERE tenant_id = ? AND action = 'TENANT_SUSPENDED'
                """, OffsetDateTime.class, tenant.id()).withOffsetSameInstant(ZoneOffset.UTC);

        audit("tenantId=" + tenant.id() + "&from=" + suspendedAt)
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].action").value("TENANT_SUSPENDED"));
        audit("tenantId=" + tenant.id() + "&to=" + suspendedAt)
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].action").value("TENANT_CREATED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"from=yesterday", "action=NONSENSE", "tenantId=1"})
    void nonsenseFiltersAreRejected(String query) throws Exception {
        assertErrorBody(audit(query), 400, "MALFORMED_REQUEST", "/platform/audit");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE public.audit_log SET actor_email = 'someone-else@example.com'",
            "DELETE FROM public.audit_log",
            "TRUNCATE public.audit_log"
    })
    void historyCannotBeRewritten(String sql) {
        assertThatExceptionOfType(DataAccessException.class).isThrownBy(() -> jdbcTemplate.execute(sql))
                .withMessageContaining("append-only");
    }

    private ResultActions audit(String query) throws Exception {
        return api.call(GET, "/platform/audit?" + query, token, null);
    }
}
