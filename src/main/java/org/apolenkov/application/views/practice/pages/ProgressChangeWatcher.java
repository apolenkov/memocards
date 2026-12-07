package org.apolenkov.application.views.practice.pages;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.shared.Registration;
import java.util.function.LongSupplier;
import org.apolenkov.application.domain.event.ProgressChangedEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ApplicationEventMulticaster;

/**
 * Subscribes a practice view to the progress change events of the application, so that the view can
 * react when the cards of its deck change their state elsewhere.
 */
final class ProgressChangeWatcher {

    private Registration registration;

    /**
     * Starts to watch the progress change events of the deck that the view shows.
     * The callback runs through {@code ui.access}, so it can change the UI from the event thread.
     *
     * @param context Spring context that holds the event multicaster
     * @param ui the UI that owns the view
     * @param currentDeckId supplier of the deck id of the view, or a negative number when it has no deck
     * @param onChange callback for an event of that deck
     */
    void attach(
            final ApplicationContext context, final UI ui, final LongSupplier currentDeckId, final Runnable onChange) {
        detach();
        final ApplicationListener<ProgressChangedEvent> listener = event -> {
            if (event.getDeckId() == currentDeckId.getAsLong()) {
                ui.access(onChange::run);
            }
        };
        final ApplicationEventMulticaster multicaster = context.getBean(ApplicationEventMulticaster.class);
        multicaster.addApplicationListener(listener);
        registration = () -> multicaster.removeApplicationListener(listener);
    }

    /**
     * Stops watching; does nothing when the view is not subscribed.
     */
    void detach() {
        if (registration != null) {
            registration.remove();
            registration = null;
        }
    }
}
