package org.apolenkov.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.apolenkov.application.config.CustomPostgreSQLContainer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Restores a dump of the application database into a new empty database of the same container,
 * with the options and the gzip stream of the backup script and of the restore steps.
 */
@DisplayName("Backup restore integration tests")
class BackupRestoreIntegrationTest extends BaseIntegrationTest {

    private static final String EMAIL = "backup-restore@example.com";
    private static final String MIGRATIONS = "SELECT version FROM flyway_schema_history ORDER BY installed_rank";
    private static final String USERS = "SELECT name FROM users WHERE email = ?";

    private final String restoredDatabase =
            "restored_" + UUID.randomUUID().toString().replace("-", "");

    private final CustomPostgreSQLContainer container = CustomPostgreSQLContainer.getInstance();

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void prepare() {
        jdbc.execute("CREATE DATABASE " + restoredDatabase);
        jdbc.update("INSERT INTO users (email, name) VALUES (?, ?)", EMAIL, "Restored");
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM users WHERE email = ?", EMAIL);
        jdbc.execute("DROP DATABASE IF EXISTS " + restoredDatabase + " WITH (FORCE)");
    }

    @Test
    @DisplayName("A dump of the migrated schema restores into an empty database with its data")
    void dumpRestoresSchemaAndData() throws Exception {
        final String user = container.getUsername();

        final var run = container.execInContainer(
                "sh",
                "-c",
                "pg_dump -U " + user + " -d " + container.getDatabaseName()
                        + " --format=custom --no-owner --no-acl | gzip | gunzip"
                        + " | pg_restore -U " + user + " -d " + restoredDatabase
                        + " --no-owner --no-acl --exit-on-error");

        assertThat(run.getExitCode()).as(run.getStderr()).isZero();
        final String url = container.getJdbcUrl().replace("/" + container.getDatabaseName(), "/" + restoredDatabase);
        final JdbcTemplate restored = new JdbcTemplate(new DriverManagerDataSource(url, user, container.getPassword()));
        assertThat(restored.queryForList(MIGRATIONS, String.class))
                .isNotEmpty()
                .isEqualTo(jdbc.queryForList(MIGRATIONS, String.class));
        assertThat(restored.queryForList(USERS, String.class, EMAIL)).containsExactly("Restored");
    }
}
