package org.apolenkov.application.views.shared.utils;

import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.ComponentEventListener;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;

/**
 * Shared dialog layouts and button behavior.
 */
public final class DialogHelper {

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
