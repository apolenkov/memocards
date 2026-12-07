package org.apolenkov.application.infrastructure.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apolenkov.application.config.CustomPostgreSQLContainer;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Runs the migration that makes email addresses case-insensitive on data that was written before it:
 * the migrations up to V9 first, then the rest.
 */
@DisplayName("Email migration integration tests")
class EmailMigrationIntegrationTest {

    private static CustomPostgreSQLContainer container;

    @BeforeAll
    static void startContainer() {
        container = CustomPostgreSQLContainer.getInstance();
        container.start();
    }

    @Test
    @DisplayName("Existing addresses become lower case and are unique without regard to case")
    void existingAddressesBecomeLowerCase() throws SQLException {
        final String url = newDatabase();
        migrate(url, "9");
        execute(
                url,
                "INSERT INTO users (email, name) VALUES ('Mixed.Case@Example.com', 'Mixed'), ('plain@example.com', 'Plain')");

        migrate(url, null);

        assertThat(emails(url)).containsExactly("mixed.case@example.com", "plain@example.com");
        assertThatThrownBy(() -> execute(url, "INSERT INTO users (email, name) VALUES ('PLAIN@example.com', 'Other')"))
                .isInstanceOf(SQLException.class);
    }

    @Test
    @DisplayName("Two accounts that differ only in letter case stop the migration and stay untouched")
    void duplicatesStopTheMigration() throws SQLException {
        final String url = newDatabase();
        migrate(url, "9");
        execute(
                url,
                "INSERT INTO users (email, name) VALUES ('Dup@Example.com', 'Upper'), ('dup@example.com', 'Lower')");

        assertThatThrownBy(() -> migrate(url, null)).hasMessageContaining("letter case");

        assertThat(emails(url)).containsExactlyInAnyOrder("Dup@Example.com", "dup@example.com");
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

    private static List<String> emails(final String url) throws SQLException {
        final List<String> result = new ArrayList<>();
        try (Connection connection =
                        DriverManager.getConnection(url, container.getUsername(), container.getPassword());
                PreparedStatement statement = connection.prepareStatement("SELECT email FROM users ORDER BY email");
                ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                result.add(rows.getString(1));
            }
        }
        return result;
    }
}
