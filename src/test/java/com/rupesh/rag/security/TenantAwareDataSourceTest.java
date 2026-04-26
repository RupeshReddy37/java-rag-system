package com.rupesh.rag.security;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.Statement;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class TenantAwareDataSourceTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void appliesJwtTenantAndResetsPostgresConnectionBeforeReturningItToPool() throws Exception {
        DataSource delegate = mock(DataSource.class);
        Connection physical = mock(Connection.class);
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        PreparedStatement contextStatement = mock(PreparedStatement.class);
        Statement resetStatement = mock(Statement.class);
        when(delegate.getConnection()).thenReturn(physical);
        when(physical.getMetaData()).thenReturn(metadata);
        when(metadata.getDatabaseProductName()).thenReturn("PostgreSQL");
        when(physical.prepareStatement(anyString())).thenReturn(contextStatement);
        when(physical.createStatement()).thenReturn(resetStatement);

        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("tenant_id", "tenant-a")
                .build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(
                jwt, java.util.List.of(new SimpleGrantedAuthority("SCOPE_rag.read"))));

        Connection connection = new TenantAwareDataSource(delegate, "tenant_id").getConnection();
        connection.close();

        verify(contextStatement).setString(1, "tenant-a");
        verify(resetStatement).execute("RESET app.tenant_id");
        verify(physical).close();
    }

    @Test
    void leavesNonPostgresConnectionsUntouched() throws Exception {
        DataSource delegate = mock(DataSource.class);
        Connection physical = mock(Connection.class);
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        when(delegate.getConnection()).thenReturn(physical);
        when(physical.getMetaData()).thenReturn(metadata);
        when(metadata.getDatabaseProductName()).thenReturn("H2");

        Connection connection = new TenantAwareDataSource(delegate, "tenant_id").getConnection();

        org.assertj.core.api.Assertions.assertThat(connection).isSameAs(physical);
        verify(physical, never()).prepareStatement(anyString());
    }
}
