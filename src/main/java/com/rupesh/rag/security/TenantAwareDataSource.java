package com.rupesh.rag.security;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

/** Applies the authenticated tenant to every PostgreSQL connection before SQL can execute. */
public final class TenantAwareDataSource extends DelegatingDataSource {

    private static final String APPLY_CONTEXT_SQL =
            "SELECT set_config('app.tenant_id', ?, false)";
    private final String tenantClaim;

    public TenantAwareDataSource(DataSource targetDataSource, String tenantClaim) {
        super(targetDataSource);
        this.tenantClaim = tenantClaim;
    }

    @Override
    public Connection getConnection() throws SQLException {
        return prepare(super.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return prepare(super.getConnection(username, password));
    }

    private Connection prepare(Connection connection) throws SQLException {
        if (!isPostgres(connection)) {
            return connection;
        }
        try (PreparedStatement statement = connection.prepareStatement(APPLY_CONTEXT_SQL)) {
            statement.setString(1, authenticatedTenant());
            statement.execute();
        } catch (SQLException ex) {
            connection.close();
            throw ex;
        }
        return resetOnClose(connection);
    }

    private boolean isPostgres(Connection connection) throws SQLException {
        return connection.getMetaData().getDatabaseProductName().toLowerCase(java.util.Locale.ROOT).contains("postgresql");
    }

    private String authenticatedTenant() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            return "";
        }
        Object value = jwt.getClaims().get(tenantClaim);
        return value == null ? "" : value.toString().trim();
    }

    private Connection resetOnClose(Connection connection) {
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("close") && !connection.isClosed()) {
                        try (Statement statement = connection.createStatement()) {
                            statement.execute("RESET app.tenant_id");
                        } finally {
                            connection.close();
                        }
                        return null;
                    }
                    try {
                        return method.invoke(connection, arguments);
                    } catch (InvocationTargetException ex) {
                        throw ex.getCause();
                    }
                });
    }
}
