package org.apolenkov.application.views.deck.components.grid;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.views.deck.constants.DeckConstants;

/**
 * Builds the component of one card of {@link DeckCardList}.
 *
 * @param translate resolves a message key in the locale of the list
 * @param onEdit called to edit a card
 * @param onToggleKnown called to toggle the known status of a card
 * @param onDelete called to delete a card
 */
record DeckCardItemFactory(
        UnaryOperator<String> translate, Consumer<Card> onEdit, Consumer<Card> onToggleKnown, Consumer<Card> onDelete) {

    /**
     * Creates a card component for a single card.
     * Called for each visible item in the current page.
     *
     * @param card the card to create a card for
     * @param knownCardIds set of known card IDs (pre-loaded to avoid N cache hits)
     * @return the card component
     */
    Div create(final Card card, final Set<Long> knownCardIds) {
        final Div cardDiv = new Div();
        cardDiv.addClassName("card-card");

        // Check known status from pre-loaded set (prevents N+50 cache hits per render)
        final boolean isKnown = knownCardIds.contains(card.getId());

        // Note: Filter logic is handled in DataProvider to avoid breaking VirtualList scroll
        // Hiding items in the renderer breaks VirtualList's virtual scrolling

        // Add known/unknown class for styling (green/blue left border)
        if (isKnown) {
            cardDiv.addClassName("card-card--known");
        } else {
            cardDiv.addClassName("card-card--unknown");
        }

        cardDiv.getStyle().set("width", "100%");
        cardDiv.getStyle().set("max-width", "100%");
        cardDiv.getStyle().set("cursor", "pointer"); // Indicate double-clickable

        // Add double-click listener to open edit dialog
        cardDiv.getElement().addEventListener("dblclick", e -> onEdit.accept(card));

        // Card content (clickable area)
        final VerticalLayout cardContent = new VerticalLayout();
        cardContent.setPadding(true);
        cardContent.setSpacing(true);
        cardContent.setWidthFull();

        // Header row: Front text + Known indicator + Actions
        final HorizontalLayout headerRow = new HorizontalLayout();
        headerRow.setWidthFull();
        headerRow.setAlignItems(FlexComponent.Alignment.CENTER);
        headerRow.setJustifyContentMode(FlexComponent.JustifyContentMode.BETWEEN);

        // Front text (grows to fill space)
        final Span frontText = new Span(card.getFrontText());
        frontText.addClassName("card-front");
        frontText.getStyle().set("flex-grow", "1");

        // Right section: Known indicator + Actions
        final HorizontalLayout rightSection = new HorizontalLayout();
        rightSection.setSpacing(true);
        rightSection.setAlignItems(FlexComponent.Alignment.CENTER);

        // Known indicator (checkmark if card is known) - hidden via CSS, replaced with border
        if (isKnown) {
            final Span knownIndicator = new Span("✓");
            knownIndicator.addClassName("card-known-indicator");
            rightSection.add(knownIndicator);
        }

        // Desktop: action buttons (visible only on desktop via CSS)
        final HorizontalLayout desktopActions = createDesktopActionButtons(card, isKnown);
        desktopActions.addClassName("desktop-only");

        // Mobile: same action buttons (visible only on mobile via CSS)
        final HorizontalLayout mobileActions = createDesktopActionButtons(card, isKnown);
        mobileActions.addClassName("mobile-only");

        rightSection.add(desktopActions, mobileActions);
        headerRow.add(frontText, rightSection);

        // Example row (if exists)
        if (card.getExample() != null && !card.getExample().isBlank()) {
            final Span exampleText = new Span(card.getExample());
            exampleText.addClassName("card-example");
            cardContent.add(headerRow, exampleText);
        } else {
            cardContent.add(headerRow);
        }

        cardDiv.add(cardContent);
        return cardDiv;
    }

    /**
     * Creates desktop action buttons (icon buttons without text).
     *
     * @param card the card to create actions for
     * @param isKnown whether the card is known (affects button styling)
     * @return the actions buttons layout
     */
    private HorizontalLayout createDesktopActionButtons(final Card card, final boolean isKnown) {
        final HorizontalLayout buttonsLayout = new HorizontalLayout();
        buttonsLayout.setSpacing(false);
        buttonsLayout.setPadding(false);
        buttonsLayout.addClassName("card-desktop-actions");

        // Edit button
        final Button editButton = new Button();
        editButton.setIcon(VaadinIcon.EDIT.create());
        editButton.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_ICON);
        editButton
                .getElement()
                .setProperty(DeckConstants.TITLE_PROPERTY, translate.apply(DeckConstants.CARD_MENU_EDIT));
        editButton.addClickListener(e -> onEdit.accept(card));

        // Toggle known button
        final Button toggleButton = new Button();
        toggleButton.setIcon(VaadinIcon.CHECK.create());
        toggleButton.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_ICON);

        // Green color for known cards, default for unknown
        if (isKnown) {
            toggleButton.addThemeVariants(ButtonVariant.LUMO_SUCCESS);
        }

        toggleButton
                .getElement()
                .setProperty(DeckConstants.TITLE_PROPERTY, translate.apply(DeckConstants.CARD_MENU_TOGGLE));
        toggleButton.addClickListener(e -> onToggleKnown.accept(card));

        // Delete button
        final Button deleteButton = new Button();
        deleteButton.setIcon(VaadinIcon.TRASH.create());
        deleteButton.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_ERROR, ButtonVariant.LUMO_ICON);
        deleteButton
                .getElement()
                .setProperty(DeckConstants.TITLE_PROPERTY, translate.apply(DeckConstants.CARD_MENU_DELETE));
        deleteButton.addClickListener(e -> onDelete.accept(card));

        buttonsLayout.add(editButton, toggleButton, deleteButton);
        return buttonsLayout;
    }
}
