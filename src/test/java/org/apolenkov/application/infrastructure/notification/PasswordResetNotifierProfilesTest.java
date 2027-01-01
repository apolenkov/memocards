package org.apolenkov.application.infrastructure.notification;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import org.apolenkov.application.config.constants.RouteConstants;
import org.apolenkov.application.domain.port.PasswordResetNotifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

@DisplayName("Password reset notifier by profile")
class PasswordResetNotifierProfilesTest {

    @TempDir
    private Path outboxDirectory;

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(LogPasswordResetNotifier.class, UnconfiguredPasswordResetNotifier.class);

    @ParameterizedTest(name = "profiles {0} -> {1}")
    @CsvSource(
            delimiter = ';',
            value = {
                "dev; LogPasswordResetNotifier",
                "prod,demo; LogPasswordResetNotifier",
                "prod; UnconfiguredPasswordResetNotifier",
                "test; UnconfiguredPasswordResetNotifier"
            })
    @DisplayName("Only dev and the local demo deliver reset links to a private outbox")
    void shouldPickNotifierByProfile(final String profiles, final String expected) {
        runner.withPropertyValues("spring.profiles.active=" + profiles).run(context -> {
            assertThat(context).hasSingleBean(PasswordResetNotifier.class);
            assertThat(context.getBean(PasswordResetNotifier.class).getClass().getSimpleName())
                    .isEqualTo(expected);
        });
    }

    @Test
    @DisplayName("No active profile picks the unconfigured notifier")
    void shouldPickUnconfiguredNotifierWithoutActiveProfile() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(PasswordResetNotifier.class);
            assertThat(context.getBean(PasswordResetNotifier.class).getClass().getSimpleName())
                    .isEqualTo("UnconfiguredPasswordResetNotifier");
        });
    }

    @Test
    @DisplayName("The local reset link is delivered in a private file, never in the log")
    void shouldDeliverToPrivateOutbox() throws IOException {
        final String email = "reader@example.test";
        final String token = "synthetic-reset-value";
        final Logger logger = (Logger) LoggerFactory.getLogger(LogPasswordResetNotifier.class);
        final ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            final PasswordResetNotifier notifier = new LogPasswordResetNotifier(outboxDirectory);
            notifier.sendResetLink(email, token);

            try (var files = Files.list(outboxDirectory)) {
                final var delivered = files.toList();
                assertThat(delivered).hasSize(1);
                final Path file = delivered.getFirst();
                assertThat(Files.getPosixFilePermissions(file)).isEqualTo(PosixFilePermissions.fromString("rw-------"));
                assertThat(Files.readString(file)).isEqualTo("/" + RouteConstants.RESET_PASSWORD_ROUTE + "/" + token);
                assertThat(logs.list).singleElement().satisfies(event -> {
                    assertThat(event.getFormattedMessage())
                            .contains(file.toString())
                            .doesNotContain(token, email);
                });
            }
        } finally {
            logger.detachAppender(logs);
            logs.stop();
        }
    }

    @Test
    @DisplayName("An unavailable outbox does not fall back to logging the reset link")
    void shouldFailClosedWhenOutboxUnavailable() {
        final String email = "reader@example.test";
        final String token = "synthetic-reset-value";
        final Logger logger = (Logger) LoggerFactory.getLogger(LogPasswordResetNotifier.class);
        final ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            new LogPasswordResetNotifier(outboxDirectory.resolve("missing")).sendResetLink(email, token);
            assertThat(logs.list).singleElement().satisfies(event -> {
                assertThat(event.getFormattedMessage())
                        .contains("was not delivered")
                        .doesNotContain(token, email);
            });
        } finally {
            logger.detachAppender(logs);
            logs.stop();
        }
    }
}
