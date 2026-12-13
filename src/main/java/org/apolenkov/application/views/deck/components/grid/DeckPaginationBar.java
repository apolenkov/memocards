package org.apolenkov.application.views.deck.components.grid;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;

/**
 * Previous button, page number and next button of {@link DeckCardList}.
 */
final class DeckPaginationBar extends HorizontalLayout {

    private final Button previousButton;
    private final Span pageInfo;
    private final Button nextButton;

    DeckPaginationBar(final Runnable onPrevious, final Runnable onNext) {
        setWidthFull();
        setJustifyContentMode(JustifyContentMode.CENTER);
        setAlignItems(Alignment.CENTER);
        setSpacing(true);
        setPadding(true);

        previousButton = new Button(getTranslation("deck.pagination.previous"), VaadinIcon.ANGLE_LEFT.create());
        previousButton.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        previousButton.addClickListener(e -> onPrevious.run());

        pageInfo = new Span();
        pageInfo.addClassName("pagination-page-info");
        pageInfo.getStyle().set("margin", "0 var(--lumo-space-m)");

        nextButton = new Button(getTranslation("deck.pagination.next"), VaadinIcon.ANGLE_RIGHT.create());
        nextButton.setIconAfterText(true);
        nextButton.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        nextButton.addClickListener(e -> onNext.run());

        add(previousButton, pageInfo, nextButton);
    }

    void update(final boolean canGoPrevious, final boolean canGoNext, final String text) {
        previousButton.setEnabled(canGoPrevious);
        nextButton.setEnabled(canGoNext);
        pageInfo.setText(text);
    }
}
