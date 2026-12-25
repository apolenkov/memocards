package org.apolenkov.application.infrastructure.repository.jdbc.adapter;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.LocalDateTime;
import org.apolenkov.application.model.PasswordResetToken;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Checks that the JDBC adapter never writes the secret token value into the log: a reset token
 * is a credential, and a log reader must not be able to use the logged line to reset a password.
 */
@DisplayName("PasswordResetTokenJdbcAdapter logging")
class PasswordResetTokenJdbcAdapterTest {

    private static final String SECRET_TOKEN = "3f2b9c7e-secret-reset-token-value";

    private PasswordResetTokenJdbcAdapter adapter;
    private ListAppender<ILoggingEvent> logged;
    private Logger adapterLogger;
    private Level previousLevel;

    @BeforeEach
    void setUp() {
        adapter = new PasswordResetTokenJdbcAdapter(Mockito.mock(JdbcTemplate.class));

        adapterLogger = (Logger) LoggerFactory.getLogger(PasswordResetTokenJdbcAdapter.class);
        previousLevel = adapterLogger.getLevel();
        // The adapter logs at debug, so the level must be open for the appender to see the lines
        adapterLogger.setLevel(Level.DEBUG);
        logged = new ListAppender<>();
        logged.start();
        adapterLogger.addAppender(logged);
    }

    @AfterEach
    void tearDown() {
        adapterLogger.detachAppender(logged);
        adapterLogger.setLevel(previousLevel);
        logged.stop();
    }

    @Test
    @DisplayName("Saving a new or an existing token keeps the secret token value out of the log")
    void saveKeepsTokenValueOutOfLog() {
        final PasswordResetToken fresh = newToken();
        final PasswordResetToken stored = newToken();
        stored.setId(7L);

        adapter.save(fresh);
        adapter.save(stored);

        assertThat(logged.list).isNotEmpty();
        assertThat(logged.list)
                .allSatisfy(event -> assertThat(event.getFormattedMessage()).doesNotContain(SECRET_TOKEN))
                .anySatisfy(event -> assertThat(event.getFormattedMessage()).contains("user ID: " + fresh.getUserId()));
    }

    @Test
    @DisplayName("toString of the token model does not carry the token value")
    void toStringHidesTokenValue() {
        assertThat(newToken().toString()).doesNotContain(SECRET_TOKEN).contains("userId=");
    }

    private static PasswordResetToken newToken() {
        return new PasswordResetToken(SECRET_TOKEN, 42L, LocalDateTime.now().plusHours(1));
    }
}
