package com.rupesh.rag;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
class DatabaseMigrationIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("rag_migration")
            .withUsername("postgres")
            .withPassword("postgres");

    @Test
    void upgradesPopulatedVersionSixSchemaToLatestWithoutDataLoss() throws Exception {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .target(MigrationVersion.fromVersion("6"))
                .load()
                .migrate();

        UUID documentId = UUID.randomUUID();
        try (Connection connection = connection();
                PreparedStatement statement = connection.prepareStatement("""
                        INSERT INTO documents (
                            id, tenant_id, file_name, sha256_hash, storage_path, file_size,
                            mime_type, status, active_version, access_tags_json, source_metadata_json
                        ) VALUES (?, 'tenant-upgrade', 'legacy.txt', ?, 'legacy/object', 128,
                            'text/plain', 'READY', 0, '[\"finance\"]'::jsonb, '{}'::jsonb)
                        """)) {
            statement.setObject(1, documentId);
            statement.setString(2, "sha-" + documentId);
            statement.executeUpdate();
        }

        Flyway latest = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .load();
        latest.migrate();

        assertThat(latest.info().current().getVersion().getVersion()).isEqualTo("13");
        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            statement.execute("SELECT set_config('app.rls_bypass', 'on', false)");
            try (PreparedStatement query = connection.prepareStatement(
                    "SELECT tenant_id, row_version, purge_lease_owner FROM documents WHERE id = ?")) {
                query.setObject(1, documentId);
                try (ResultSet resultSet = query.executeQuery()) {
                    assertThat(resultSet.next()).isTrue();
                    assertThat(resultSet.getString("tenant_id")).isEqualTo("tenant-upgrade");
                    assertThat(resultSet.getLong("row_version")).isZero();
                    assertThat(resultSet.getString("purge_lease_owner")).isNull();
                }
            }
            try (ResultSet resultSet = statement.executeQuery("""
                    SELECT relrowsecurity, relforcerowsecurity
                      FROM pg_class
                     WHERE oid = 'documents'::regclass
                    """)) {
                assertThat(resultSet.next()).isTrue();
                assertThat(resultSet.getBoolean(1)).isTrue();
                assertThat(resultSet.getBoolean(2)).isTrue();
            }
        }
    }

    private static Connection connection() throws Exception {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }
}
