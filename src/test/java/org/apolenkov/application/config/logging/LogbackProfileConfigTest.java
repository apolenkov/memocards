package org.apolenkov.application.config.logging;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.mock.env.MockEnvironment;

/**
 * Loads the real {@code logback-spring.xml} with Spring Boot's logging system, once per profile, and reads which
 * appenders the loggers got. A profile block that drops an appender shows up here, which a read of the XML does not
 * show: logback adds the appenders of a repeated logger element to the ones it already has.
 */
@DisplayName("logback-spring.xml")
class LogbackProfileConfigTest {

    private static final String APP_LOGGER = "org.apolenkov.application";
    private static final String LOG_PATH_PROPERTY = "LOGGING_FILE_PATH";

    @TempDir
    private Path logDir;

    private String previousLogPath;

    @BeforeEach
    void pointLogFilesAtTempDir() {
        previousLogPath = System.getProperty(LOG_PATH_PROPERTY);
        System.setProperty(LOG_PATH_PROPERTY, logDir.toString());
    }

    @AfterEach
    void restoreLogging() {
        final LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        context.stop();
        if (previousLogPath == null) {
            System.clearProperty(LOG_PATH_PROPERTY);
        } else {
            System.setProperty(LOG_PATH_PROPERTY, previousLogPath);
        }
    }

    private static Logger loadLogger(final String profile, final String loggerName) {
        final MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(profile);
        final LoggingSystem system = LoggingSystem.get(Thread.currentThread().getContextClassLoader());
        system.beforeInitialize();
        system.initialize(new LoggingInitializationContext(environment), "classpath:logback-spring.xml", null);
        return ((LoggerContext) LoggerFactory.getILoggerFactory()).getLogger(loggerName);
    }

    private static List<String> appenderNames(final Logger logger) {
        final List<String> names = new ArrayList<>();
        logger.iteratorForAppenders().forEachRemaining(appender -> names.add(appender.getName()));
        return names;
    }

    @Test
    @DisplayName("Application logs reach the console in the dev profile")
    void shouldWriteApplicationLogsToConsoleInDev() {
        final Logger logger = loadLogger("dev", APP_LOGGER);

        assertThat(appenderNames(logger)).contains("CONSOLE");
    }

    @Test
    @DisplayName("Application logs reach the console in the prod profile")
    void shouldWriteApplicationLogsToConsoleInProd() {
        final Logger logger = loadLogger("prod", APP_LOGGER);

        // The prod block repeats the logger without the console appender, but logback adds appenders to the ones the
        // logger has. Container logs, and the password reset file path in the demo, depend on the console output.
        assertThat(appenderNames(logger)).contains("CONSOLE", "ASYNC_FILE", "ERROR_FILE");
    }
}
