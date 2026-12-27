package org.apolenkov.application.views.admin.components;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import java.util.function.BooleanSupplier;
import org.apolenkov.application.model.News;
import org.apolenkov.application.views.admin.constants.AdminConstants;
import org.apolenkov.application.views.shared.utils.ButtonHelper;
import org.apolenkov.application.views.shared.utils.DialogHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Dialog component for news deletion confirmation.
 * Provides a confirmation interface before deleting news articles.
 */
public final class AdminNewsDeleteDialog extends Dialog {

    private static final Logger LOGGER = LoggerFactory.getLogger(AdminNewsDeleteDialog.class);

    // Data
    private final transient News news;

    // Callbacks
    private final transient BooleanSupplier onConfirm;
    private final transient Runnable refresh;
    private final transient Runnable success;

    /**
     * Creates a new AdminNewsDeleteDialog.
     *
     * @param newsParam the news to delete
     * @param onConfirmParam returns true after deletion
     * @param refreshParam list update
     * @param successParam success notification
     */
    public AdminNewsDeleteDialog(
            final News newsParam,
            final BooleanSupplier onConfirmParam,
            final Runnable refreshParam,
            final Runnable successParam) {
        super();
        this.news = newsParam;
        this.onConfirm = onConfirmParam;
        this.refresh = refreshParam;
        this.success = successParam;
    }

    /**
     * Initializes the dialog components when attached to the UI.
     *
     * @param attachEvent the attaching event
     */
    @Override
    protected void onAttach(final AttachEvent attachEvent) {
        super.onAttach(attachEvent);
        addClassName(AdminConstants.DIALOG_SM_CLASS);
        build();
    }

    /**
     * Builds the dialog UI components and layout.
     */
    private void build() {
        final VerticalLayout layout = new VerticalLayout();
        layout.add(new H3(getTranslation(AdminConstants.ADMIN_NEWS_CONFIRM_DELETE_TITLE_KEY)));

        final Div messageContainer = createMessageContainer();
        layout.add(messageContainer);

        final HorizontalLayout buttons = createButtonLayout();
        layout.add(buttons);

        add(layout);
    }

    /**
     * Creates the message container with news title.
     *
     * @return configured message container
     */
    private Div createMessageContainer() {
        final Div messageContainer = new Div();
        messageContainer.addClassName(AdminConstants.TEXT_CENTER_CLASS);
        messageContainer.setWidthFull();

        final Span prefixSpan = new Span(getTranslation(AdminConstants.ADMIN_NEWS_CONFIRM_DELETE_PREFIX_KEY) + " ");
        final Span titleSpan = new Span(news.getTitle());
        titleSpan.addClassName(AdminConstants.ADMIN_DIALOG_CONFIRM_TITLE_CLASS);
        final Span suffixSpan = new Span(getTranslation(AdminConstants.ADMIN_NEWS_CONFIRM_DELETE_SUFFIX_KEY));

        messageContainer.add(prefixSpan, titleSpan, suffixSpan);
        return messageContainer;
    }

    /**
     * Creates the button layout with confirm and cancel buttons.
     *
     * @return configured button layout
     */
    private HorizontalLayout createButtonLayout() {
        final HorizontalLayout buttons = new HorizontalLayout();
        buttons.setSpacing(true);
        buttons.setAlignItems(FlexComponent.Alignment.CENTER);
        buttons.setJustifyContentMode(FlexComponent.JustifyContentMode.CENTER);
        buttons.setWidthFull();

        final Button confirmButton = ButtonHelper.createConfirmButton(
                getTranslation(AdminConstants.DIALOG_CONFIRM_KEY), DialogHelper.whileOpen(this, e -> {
                    if (onConfirm.getAsBoolean()) {
                        DialogHelper.afterDeletion(this, LOGGER, refresh, success);
                    }
                }));

        final Button cancelButton =
                ButtonHelper.createCancelButton(getTranslation(AdminConstants.DIALOG_CANCEL_KEY), e -> close());

        buttons.add(confirmButton, cancelButton);
        return buttons;
    }
}
