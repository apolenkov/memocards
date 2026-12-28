package org.apolenkov.application.config.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.ErrorEvent;
import com.vaadin.flow.server.ErrorHandler;
import com.vaadin.flow.server.VaadinSession;
import java.net.SocketException;
import java.sql.SQLException;
import org.apache.catalina.connector.ClientAbortException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessResourceFailureException;

@DisplayName("Vaadin error handler separates database failures from browser disconnects")
class ErrorHandlingConfigurationTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(ErrorHandlingConfiguration.class);
    private final ListAppender<ILoggingEvent> events = new ListAppender<>();
    private UI ui;
    private ErrorHandler handler;

    @BeforeEach
    void setUp() {
        events.start();
        logger.addAppender(events);
        ui = mock(UI.class);
        final VaadinSession session = mock(VaadinSession.class);
        when(ui.getSession()).thenReturn(session);
        final ErrorHandlingConfiguration configuration = new ErrorHandlingConfiguration(mock(Environment.class));
        configuration.installErrorHandler(ui);
        final ArgumentCaptor<ErrorHandler> captor = ArgumentCaptor.forClass(ErrorHandler.class);
        verify(session).setErrorHandler(captor.capture());
        handler = captor.getValue();
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(events);
        events.stop();
    }

    @Test
    @DisplayName("Connection reset from JDBC is logged as an error and schedules the normal error navigation")
    void databaseResetIsNotBrowserDisconnect() {
        final Throwable failure = new DataAccessResourceFailureException(
                "Database read failed", new SQLException("Connection reset", new SocketException("Broken pipe")));
        handler.error(new ErrorEvent(failure));

        assertThat(events.list).anyMatch(event -> event.getLevel() == Level.ERROR);
        verify(ui).access(any());
    }

    @Test
    @DisplayName("A generic broken pipe has no proven browser origin")
    void genericBrokenPipeIsNotSuppressed() {
        handler.error(new ErrorEvent(new SocketException("Broken pipe")));

        assertThat(events.list).anyMatch(event -> event.getLevel() == Level.ERROR);
        verify(ui).access(any());
    }

    @Test
    @DisplayName("Tomcat client abort, even wrapped by Vaadin, is suppressed")
    void realBrowserDisconnectIsSuppressed() {
        handler.error(new ErrorEvent(new RuntimeException(
                "Response interrupted", new ClientAbortException(new SocketException("Connection reset")))));

        assertThat(events.list).noneMatch(event -> event.getLevel() == Level.ERROR);
        verify(ui, never()).access(any());
    }
}
