package org.apolenkov.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apolenkov.application.config.CustomPostgreSQLContainer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Dumps a database with one record in the custom format and restores it into a new empty database
 * of the same container, as the backup script and the restore steps do.
 */
@DisplayName("Backup restore integration tests")
class BackupRestoreIntegrationTest extends BaseIntegrationTest {

    private static final String RECORD_LABEL = "restored";

    private CustomPostgreSQLContainer container;
    private String sourceDatabase;
    private String targetDatabase;
    private String dumpFile;

    @BeforeEach
    void createDatabases() throws SQLException {
        container = CustomPostgreSQLContainer.getInstance();
        sourceDatabase = newDatabase("backup_src");
        targetDatabase = newDatabase("backup_dst");
        dumpFile = "/tmp/" + sourceDatabase + ".dump";
        execute(sourceDatabase, "CREATE TABLE sample (id integer PRIMARY KEY, label text NOT NULL)");
        execute(sourceDatabase, "INSERT INTO sample (id, label) VALUES (1, '" + RECORD_LABEL + "')");
    }

    @AfterEach
    void dropDatabases() throws SQLException {
        dropDatabase(sourceDatabase);
        dropDatabase(targetDatabase);
    }

    @Test
    @DisplayName("A custom-format pg_dump restores into a new empty database with the record intact")
    void dumpRestoresRecord() throws Exception {
        final var dump = container.execInContainer(
                "pg_dump",
                "-U",
                container.getUsername(),
                "-d",
                sourceDatabase,
                "--format=custom",
                "--no-owner",
                "--no-acl",
                "-f",
                dumpFile);
        assertThat(dump.getExitCode()).as(dump.getStderr()).isZero();

        final var restore = container.execInContainer(
                "pg_restore",
                "-U",
                container.getUsername(),
                "-d",
                targetDatabase,
                "--no-owner",
                "--no-acl",
                "--exit-on-error",
                dumpFile);
        assertThat(restore.getExitCode()).as(restore.getStderr()).isZero();

        assertThat(labels(targetDatabase)).containsExactly(RECORD_LABEL);
    }

    private String newDatabase(final String prefix) throws SQLException {
        final String name = prefix + "_" + UUID.randomUUID().toString().replace("-", "");
        execute(container.getDatabaseName(), "CREATE DATABASE " + name);
        return name;
    }

    private void dropDatabase(final String name) throws SQLException {
        execute(container.getDatabaseName(), "DROP DATABASE IF EXISTS " + name + " WITH (FORCE)");
    }

    private void execute(final String database, final String sql) throws SQLException {
        try (Connection connection = connect(database);
                Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private List<String> labels(final String database) throws SQLException {
        final List<String> result = new ArrayList<>();
        try (Connection connection = connect(database);
                Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT label FROM sample ORDER BY id")) {
            while (rows.next()) {
                result.add(rows.getString(1));
            }
        }
        return result;
    }

    private Connection connect(final String database) throws SQLException {
        final String url = container.getJdbcUrl().replace("/" + container.getDatabaseName(), "/" + database);
        return DriverManager.getConnection(url, container.getUsername(), container.getPassword());
    }
}
