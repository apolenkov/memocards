package org.apolenkov.application.views.practice.pages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.UI;
import java.util.concurrent.atomic.AtomicLong;
import org.apolenkov.application.domain.event.ProgressChangedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationContext;
import org.springframework.context.event.ApplicationEventMulticaster;
import org.springframework.context.event.SimpleApplicationEventMulticaster;

@DisplayName("ProgressChangeWatcher Tests")
class ProgressChangeWatcherTest {

    private static final long DECK_ID = 7L;

    private final ApplicationEventMulticaster multicaster = new SimpleApplicationEventMulticaster();
    private final UI browserUi = mock(UI.class);
    private final AtomicLong currentDeck = new AtomicLong(DECK_ID);
    private final ApplicationContext context = mock(ApplicationContext.class);
    private ProgressChangeWatcher watcher;
    private Runnable onChange;

    @BeforeEach
    void setUp() {
        when(context.getBean(ApplicationEventMulticaster.class)).thenReturn(multicaster);
        watcher = new ProgressChangeWatcher();
        onChange = mock(Runnable.class);
    }

    private void publish(final long deckId) {
        multicaster.multicastEvent(new ProgressChangedEvent(this, deckId));
    }

    @Test
    @DisplayName("Should hand an event of the current deck to browserUi.access")
    void shouldHandEventOfCurrentDeckToUiAccess() {
        watcher.attach(context, browserUi, currentDeck::get, onChange);

        publish(DECK_ID);

        final ArgumentCaptor<com.vaadin.flow.server.Command> command =
                ArgumentCaptor.forClass(com.vaadin.flow.server.Command.class);
        verify(browserUi).access(command.capture());
        command.getValue().execute();
        verify(onChange).run();
    }

    @Test
    @DisplayName("Should ignore an event of another deck")
    void shouldIgnoreEventOfAnotherDeck() {
        watcher.attach(context, browserUi, currentDeck::get, onChange);

        publish(DECK_ID + 1);

        verify(browserUi, never()).access(any(com.vaadin.flow.server.Command.class));
    }

    @Test
    @DisplayName("Should ignore every event while the view has no deck")
    void shouldIgnoreEventsWithoutDeck() {
        currentDeck.set(-1L);
        watcher.attach(context, browserUi, currentDeck::get, onChange);

        publish(DECK_ID);

        verify(browserUi, never()).access(any(com.vaadin.flow.server.Command.class));
    }

    @Test
    @DisplayName("Should stop reacting after detach and allow detach twice")
    void shouldStopAfterDetach() {
        watcher.attach(context, browserUi, currentDeck::get, onChange);
        watcher.detach();
        watcher.detach();

        publish(DECK_ID);

        verify(browserUi, never()).access(any(com.vaadin.flow.server.Command.class));
        assertThat(onChange).isNotNull();
    }

    @Test
    @DisplayName("Should keep one subscription when attached twice")
    void shouldKeepOneSubscriptionWhenAttachedTwice() {
        watcher.attach(context, browserUi, currentDeck::get, onChange);
        watcher.attach(context, browserUi, currentDeck::get, onChange);

        publish(DECK_ID);

        verify(browserUi).access(any(com.vaadin.flow.server.Command.class));
    }
}
