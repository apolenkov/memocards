package org.apolenkov.application.config.security;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.List;
import org.slf4j.LoggerFactory;

/**
 * Collects the lines that the application writes to its audit log while a test runs.
 */
final class AuditLogCapture implements AutoCloseable {

    private final Logger logger = (Logger) LoggerFactory.getLogger("org.apolenkov.application.audit");
    private final ListAppender<ILoggingEvent> lines = new ListAppender<>();

    AuditLogCapture() {
        lines.start();
        logger.addAppender(lines);
    }

    /**
     * Returns the audit lines written so far.
     *
     * @return the formatted messages
     */
    List<String> messages() {
        return lines.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    /**
     * Returns the audit events written so far, so a test can also look at the attached exception.
     *
     * @return the logging events
     */
    List<ILoggingEvent> events() {
        return List.copyOf(lines.list);
    }

    @Override
    public void close() {
        logger.detachAppender(lines);
        lines.stop();
    }
}
