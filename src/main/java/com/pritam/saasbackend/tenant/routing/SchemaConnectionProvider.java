package com.pritam.saasbackend.tenant.routing;

import com.pritam.saasbackend.tenant.domain.SchemaName;
import com.zaxxer.hikari.HikariDataSource;
import org.hibernate.engine.jdbc.connections.spi.MultiTenantConnectionProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Lends pool connections to Hibernate with {@code search_path} pointing at exactly one schema
 * (spec 8.6, 9.2).
 * <p>
 * All tenants share one pool, so the dangerous moment is the return: a connection that goes back
 * still pointing at tenant A would serve A's data to whoever gets it next. Every connection is
 * therefore reset before it is returned, and one that cannot be reset is thrown away.
 */
@Component
public class SchemaConnectionProvider implements MultiTenantConnectionProvider<String> {

    private static final Logger log = LoggerFactory.getLogger(SchemaConnectionProvider.class);

    private final transient DataSource dataSource;

    public SchemaConnectionProvider(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public Connection getConnection(String schema) throws SQLException {
        SchemaName.requireRoutable(schema);
        Connection connection = dataSource.getConnection();
        try {
            // In a transaction a later rollback would silently undo the setting.
            if (!connection.getAutoCommit()) {
                throw new SQLException("The pool must hand out connections in auto-commit mode");
            }
            // A bind parameter, not string concatenation. false = for the session, not the transaction.
            try (PreparedStatement statement =
                         connection.prepareStatement("SELECT set_config('search_path', ?, false)")) {
                statement.setString(1, schema);
                statement.execute();
            }
            return connection;
        } catch (SQLException | RuntimeException exception) {
            releaseConnection(schema, connection);
            throw exception;
        }
    }

    @Override
    public void releaseConnection(String schema, Connection connection) throws SQLException {
        try {
            // Leftover transaction: end it first, or its rollback would also undo the reset.
            if (!connection.getAutoCommit()) {
                connection.rollback();
                connection.setAutoCommit(true);
            }
            try (Statement statement = connection.createStatement()) {
                statement.execute("RESET search_path");
            }
        } catch (SQLException exception) {
            log.error("Could not reset search_path; discarding the connection", exception);
            discard(connection);
        }
        connection.close();
    }

    /** Marks the connection so the pool destroys it on close instead of lending it again. */
    private void discard(Connection connection) throws SQLException {
        if (dataSource.isWrapperFor(HikariDataSource.class)) {
            dataSource.unwrap(HikariDataSource.class).evictConnection(connection);
        } else {
            connection.abort(Runnable::run);
        }
    }

    /** Used by Hibernate at startup only, for metadata and for validating the entity mappings. */
    @Override
    public Connection getAnyConnection() throws SQLException {
        return getConnection(SchemaName.TEMPLATE);
    }

    @Override
    public void releaseAnyConnection(Connection connection) throws SQLException {
        releaseConnection(SchemaName.TEMPLATE, connection);
    }

    /** Keep one connection per transaction; never swap it between statements. */
    @Override
    public boolean supportsAggressiveRelease() {
        return false;
    }

    @Override
    public boolean isUnwrappableAs(Class<?> unwrapType) {
        return unwrapType.isInstance(this);
    }

    @Override
    public <T> T unwrap(Class<T> unwrapType) {
        return unwrapType.cast(this);
    }
}
