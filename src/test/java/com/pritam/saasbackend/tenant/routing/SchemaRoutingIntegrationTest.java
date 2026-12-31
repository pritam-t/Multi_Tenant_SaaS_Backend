package com.pritam.saasbackend.tenant.routing;

import com.pritam.saasbackend.role.persistence.RoleRepository;
import com.pritam.saasbackend.support.SmallPoolIntegrationTest;
import com.pritam.saasbackend.support.TestApi;
import com.pritam.saasbackend.support.TestApi.TestTenant;
import com.pritam.saasbackend.tenant.context.TenantContext;
import com.pritam.saasbackend.tenant.persistence.TenantRepository;
import com.pritam.saasbackend.tenantuser.persistence.TenantUserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/** The pool never hands out a connection that still points at a tenant (spec 9.2). Pool of two. */
@SmallPoolIntegrationTest
class SchemaRoutingIntegrationTest {

    private static final String DEFAULT_PATH = "\"$user\", public";

    @Autowired
    private SchemaConnectionProvider provider;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private TestApi api;

    @Autowired
    private TenantUserRepository tenantUserRepository;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    void connectionPointsAtTheTenantOnlyWhileItIsLent() throws Exception {
        TestTenant tenant = api.createTenant();

        Connection connection = provider.getConnection(tenant.schema());
        assertThat(searchPath(connection)).as("the tenant only, without public").isEqualTo(tenant.schema());
        provider.releaseConnection(tenant.schema(), connection);

        assertWholePoolIsClean();
    }

    @Test
    void connectionReturnedInTheMiddleOfATransactionIsStillReset() throws Exception {
        TestTenant tenant = api.createTenant();

        Connection connection = provider.getConnection(tenant.schema());
        connection.setAutoCommit(false);
        searchPath(connection);
        provider.releaseConnection(tenant.schema(), connection);

        assertWholePoolIsClean();
    }

    @Test
    void connectionWithAFailedTransactionIsStillReset() throws Exception {
        TestTenant tenant = api.createTenant();

        Connection connection = provider.getConnection(tenant.schema());
        connection.setAutoCommit(false);
        assertThatExceptionOfType(SQLException.class).isThrownBy(() -> execute(connection, "SELECT 1/0"));
        provider.releaseConnection(tenant.schema(), connection);

        assertWholePoolIsClean();
    }

    @Test
    void connectionThatCannotBeResetIsThrownAway() throws Exception {
        TestTenant tenant = api.createTenant();
        Connection broken = provider.getConnection(tenant.schema());
        int brokenPid = backendPid(broken);
        try (Connection other = dataSource.getConnection()) {
            execute(other, "SELECT pg_terminate_backend(" + brokenPid + ")");
        }

        provider.releaseConnection(tenant.schema(), broken);

        assertThat(assertWholePoolIsClean()).doesNotContain(brokenPid);
    }

    @Test
    void rollbackInsideATenantTransactionLeavesNothingBehind() throws Exception {
        TestTenant tenant = api.createTenant();

        TenantContext.call(tenant.context(), () -> transactionTemplate.execute(status -> {
            assertThat(tenantUserRepository.count()).isEqualTo(1);
            status.setRollbackOnly();
            return null;
        }));

        assertWholePoolIsClean();
    }

    @Test
    void hostileSchemaNamesNeverReachTheDatabase() {
        assertThatIllegalArgumentException().isThrownBy(() -> provider.getConnection("pg_catalog"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> provider.getConnection("t_aaaaaaaaaaaa, public"));
    }

    @Test
    void tenantTablesAreUnreachableWithoutATenant() {
        assertThatExceptionOfType(DataAccessException.class).isThrownBy(() -> tenantUserRepository.count());
        assertThatExceptionOfType(DataAccessException.class).isThrownBy(() -> roleRepository.count());
    }

    @Test
    void publicTablesWorkWithAndWithoutATenant() throws Exception {
        TestTenant tenant = api.createTenant();

        assertThat(tenantRepository.findById(tenant.id())).isPresent();
        assertThat(TenantContext.call(tenant.context(), () -> tenantRepository.findById(tenant.id()))).isPresent();
    }

    /** Takes every connection of the pool at once, so none can hide. @return their backend process ids */
    private Set<Integer> assertWholePoolIsClean() throws SQLException {
        Set<Integer> pids = new HashSet<>();
        try (Connection first = dataSource.getConnection(); Connection second = dataSource.getConnection()) {
            for (Connection connection : Set.of(first, second)) {
                assertThat(searchPath(connection)).isEqualTo(DEFAULT_PATH);
                pids.add(backendPid(connection));
            }
        }
        assertThat(pids).hasSize(2);
        return pids;
    }

    private static String searchPath(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SHOW search_path")) {
            result.next();
            return result.getString(1);
        }
    }

    private static int backendPid(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT pg_backend_pid()")) {
            result.next();
            return result.getInt(1);
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
