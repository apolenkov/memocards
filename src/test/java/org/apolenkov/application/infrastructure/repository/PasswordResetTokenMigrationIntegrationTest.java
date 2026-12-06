package org.apolenkov.application.infrastructure.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.UUID;
import org.apolenkov.application.config.CustomPostgreSQLContainer;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Runs the migration that adds the issue time to reset tokens on data written before it.
 */
@DisplayName("Password reset token migration integration tests")
class PasswordResetTokenMigrationIntegrationTest {

    private static CustomPostgreSQLContainer container;

    @BeforeAll
    static void startContainer() {
        container = CustomPostgreSQLContainer.getInstance();
        container.start();
    }

    @Test
    @DisplayName("A token written before the migration gets its issue time from the 24 hour lifetime")
    void existingTokenGetsIssueTime() throws SQLException {
        final String url = newDatabase();
        migrate(url, "9");
        execute(url, "INSERT INTO users (email, name) VALUES ('token-owner@example.com', 'Owner')");
        execute(
                url,
                "INSERT INTO password_reset_tokens (token, user_id, expires_at, used) "
                        + "SELECT 'hash-1', id, TIMESTAMP '2030-01-02 10:00:00', false FROM users");

        migrate(url, null);

        assertThat(createdAt(url, "hash-1")).isEqualTo(LocalDateTime.of(2030, 1, 1, 10, 0, 0));
    }

    @Test
    @DisplayName("A token written without an issue time after the migration gets the current time")
    void newTokenGetsCurrentTime() throws SQLException {
        final String url = newDatabase();
        migrate(url, null);
        execute(url, "INSERT INTO users (email, name) VALUES ('token-owner@example.com', 'Owner')");
        execute(
                url,
                "INSERT INTO password_reset_tokens (token, user_id, expires_at, used) "
                        + "SELECT 'hash-2', id, TIMESTAMP '2030-01-02 10:00:00', false FROM users");

        assertThat(createdAt(url, "hash-2")).isAfter(LocalDateTime.now().minusMinutes(5));
    }

    private static String newDatabase() throws SQLException {
        final String name = "mig_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = DriverManager.getConnection(
                        container.getJdbcUrl(), container.getUsername(), container.getPassword());
                Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE " + name);
        }
        return "jdbc:postgresql://" + container.getHost() + ":" + container.getMappedPort(5432) + "/" + name;
    }

    private static void migrate(final String url, final String target) {
        final var configuration = Flyway.configure()
                .dataSource(url, container.getUsername(), container.getPassword())
                .locations("classpath:db/migration");
        if (target != null) {
            configuration.target(MigrationVersion.fromVersion(target));
        }
        configuration.load().migrate();
    }

    private static void execute(final String url, final String sql) throws SQLException {
        try (Connection connection =
                        DriverManager.getConnection(url, container.getUsername(), container.getPassword());
                Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static LocalDateTime createdAt(final String url, final String token) throws SQLException {
        try (Connection connection =
                        DriverManager.getConnection(url, container.getUsername(), container.getPassword());
                PreparedStatement statement =
                        connection.prepareStatement("SELECT created_at FROM password_reset_tokens WHERE token = ?")) {
            statement.setString(1, token);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    throw new IllegalStateException("No token row for " + token);
                }
                return rows.getObject(1, LocalDateTime.class);
            }
        }
    }
}
