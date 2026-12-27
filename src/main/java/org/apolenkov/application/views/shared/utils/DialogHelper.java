package org.apolenkov.application.views.shared.utils;

import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.ComponentEventListener;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.StringJoiner;
import org.slf4j.Logger;

/**
 * Shared dialog layouts and button behavior.
 */
public final class DialogHelper {

    /**
     * Describes each cause without including exception messages or suppressed data.
     *
     * @param failure original failure
     * @return exception types and their first stack frames
     */
    public static String describeFailure(final Throwable failure) {
        final Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        final StringJoiner chain = new StringJoiner(" -> ");
        for (Throwable cause = failure; cause != null && seen.add(cause); cause = cause.getCause()) {
            final StackTraceElement[] trace = cause.getStackTrace();
            final String location = trace.length == 0 ? "" : " at " + trace[0];
            chain.add(cause.getClass().getName() + location);
        }
        return chain.toString();
    }

    /**
     * Closes a completed deletion before updating the page.
     *
     * @param dialog confirmation to close
     * @param logger logger for the originating view
     * @param refresh page update
     * @param success notification after a successful refresh
     */
    public static void afterDeletion(
            final Dialog dialog, final Logger logger, final Runnable refresh, final Runnable success) {
        dialog.close();
        try {
            refresh.run();
        } catch (RuntimeException ex) {
            logger.warn("Refresh after deletion failed: {}", describeFailure(ex));
            NotificationHelper.showInfo(dialog.getTranslation("common.deletedReload"));
            return;
        }
        success.run();
    }

    private DialogHelper() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Ignores clicks queued before the browser acknowledged that the dialog closed.
     * Validation and write failures leave the dialog open for a retry.
     *
     * @param dialog dialog that owns the button
     * @param action click handler for the write
     * @return a listener that checks the server-side dialog state on every click
     */
    public static ComponentEventListener<ClickEvent<Button>> whileOpen(
            final Dialog dialog, final ComponentEventListener<ClickEvent<Button>> action) {
        return event -> {
            if (dialog.isOpened()) {
                action.onComponentEvent(event);
            }
        };
    }

    /**
     * Creates a standard button layout for dialogs.
     * Creates a horizontal layout with consistent spacing, alignment, and justification
     * commonly used for dialog action buttons.
     *
     * @return configured HorizontalLayout for dialog buttons
     */
    public static HorizontalLayout createButtonLayout() {
        final HorizontalLayout buttons = new HorizontalLayout();
        buttons.setSpacing(true);
        buttons.setAlignItems(FlexComponent.Alignment.CENTER);
        buttons.setJustifyContentMode(FlexComponent.JustifyContentMode.CENTER);
        buttons.setWidthFull();
        return buttons;
    }
}
