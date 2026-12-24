package org.apolenkov.application.views.deck.components;

import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import org.apolenkov.application.views.deck.constants.DeckConstants;

/**
 * Placeholder that the deck view shows while the deck is being loaded.
 */
public final class DeckLoadingState {

    private DeckLoadingState() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Creates the placeholder.
     *
     * @param title translated loading message
     * @return configured container
     */
    public static VerticalLayout create(final String title) {
        final VerticalLayout loadingContainer = new VerticalLayout();
        loadingContainer.setSpacing(true);
        loadingContainer.setWidthFull();
        loadingContainer.addClassName(DeckConstants.CONTAINER_MD_CLASS);
        loadingContainer.addClassName(DeckConstants.DECKS_SECTION_CLASS);
        loadingContainer.addClassName(DeckConstants.SURFACE_PANEL_CLASS);
        loadingContainer.setAlignItems(FlexComponent.Alignment.CENTER);

        final VerticalLayout loadingSection = new VerticalLayout();
        loadingSection.setSpacing(true);
        loadingSection.setPadding(true);
        loadingSection.setWidthFull();
        loadingSection.addClassName(DeckConstants.DECK_VIEW_SECTION_CLASS);
        loadingSection.addClassName(DeckConstants.SURFACE_PANEL_CLASS);
        loadingSection.addClassName(DeckConstants.CONTAINER_MD_CLASS);

        final H2 loadingTitle = new H2(title);
        loadingTitle.addClassName(DeckConstants.DECK_VIEW_TITLE_CLASS);

        loadingSection.add(loadingTitle);
        loadingContainer.add(loadingSection);
        return loadingContainer;
    }
}
