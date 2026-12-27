package org.apolenkov.application.views.deck.components;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockStatic;

import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.contextmenu.ContextMenu;
import com.vaadin.flow.component.contextmenu.MenuItem;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.shared.Registration;
import java.util.ArrayList;
import java.util.List;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.deck.constants.DeckConstants;
import org.apolenkov.application.views.shared.components.MenuButton;
import org.apolenkov.application.views.shared.utils.NavigationHelper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("Deck detail header actions")
class DeckDetailHeaderTest {

    private final DeckDetailHeader header = new DeckDetailHeader();
    private final List<String> actions = new ArrayList<>();

    @Test
    @DisplayName("The title and statistics reflect the selected deck and back returns to decks")
    void showsDeckAndBack() {
        assertThat(ComponentTree.findAll(header, H2.class))
                .extracting(H2::getText)
                .containsExactly(header.getTranslation(DeckConstants.DECK_LOADING));
        header.setDeckTitle("Birds");
        header.setDeckStats("3 cards");
        assertThat(ComponentTree.findAll(header, H2.class))
                .extracting(H2::getText)
                .containsExactly("Birds");
        assertThat(ComponentTree.findAll(header, Span.class))
                .extracting(Span::getText)
                .contains("3 cards");

        try (MockedStatic<NavigationHelper> navigation = mockStatic(NavigationHelper.class)) {
            ComponentTree.click(button(DeckConstants.DECKS_TITLE_KEY));
            navigation.verify(NavigationHelper::navigateToDecks);
        }
    }

    @Test
    @DisplayName("Every desktop action and both add-card controls execute the corresponding command")
    void desktopActions() {
        registerActions();

        ComponentTree.click(button(DeckConstants.DECK_START_SESSION));
        ComponentTree.click(button(DeckConstants.DECK_START_DUE_SESSION));
        ComponentTree.click(button(DeckConstants.DECK_RESET_PROGRESS));
        ComponentTree.click(button(DeckConstants.COMMON_EDIT));
        ComponentTree.click(button(DeckConstants.COMMON_DELETE));
        final List<Button> add = buttons(DeckConstants.DECK_ADD_CARD);
        assertThat(add).hasSize(2);
        add.forEach(ComponentTree::click);

        assertThat(actions).containsExactly("practice", "due", "reset", "edit", "delete", "add", "add");
    }

    @Test
    @DisplayName("The mobile menu displays and dispatches the equivalent five actions")
    void mobileActions() {
        registerActions();
        final List<MenuItem> items = mobileItems();
        final List<String> captions = List.of(
                DeckConstants.DECK_MENU_PRACTICE,
                DeckConstants.DECK_MENU_PRACTICE_DUE,
                DeckConstants.DECK_MENU_RESET,
                DeckConstants.DECK_MENU_EDIT,
                DeckConstants.DECK_MENU_DELETE);
        assertThat(items)
                .extracting(MenuItem::getText)
                .containsExactlyElementsOf(
                        captions.stream().map(header::getTranslation).toList());

        items.forEach(item -> ComponentUtil.fireEvent(item, new ClickEvent<>(item)));

        assertThat(actions).containsExactly("practice", "due", "reset", "edit", "delete");
    }

    @Test
    @DisplayName("Removed actions no longer run from either layout")
    void removingListenersDoesNotRunOldActions() {
        registerActions().forEach(Registration::remove);
        ComponentTree.click(button(DeckConstants.DECK_START_SESSION));
        ComponentTree.click(button(DeckConstants.DECK_START_DUE_SESSION));
        ComponentTree.click(button(DeckConstants.DECK_RESET_PROGRESS));
        ComponentTree.click(button(DeckConstants.COMMON_EDIT));
        ComponentTree.click(button(DeckConstants.COMMON_DELETE));
        buttons(DeckConstants.DECK_ADD_CARD).forEach(ComponentTree::click);
        mobileItems().forEach(item -> ComponentUtil.fireEvent(item, new ClickEvent<>(item)));

        assertThat(actions).isEmpty();
    }

    private List<Registration> registerActions() {
        // Find the actual component tree first; actions are registered on the rendered buttons and menu.
        ComponentTree.findAll(header, Button.class);
        return List.of(
                header.addPracticeClickListener(event -> actions.add("practice")),
                header.addDuePracticeClickListener(event -> actions.add("due")),
                header.addResetProgressClickListener(event -> actions.add("reset")),
                header.addEditDeckClickListener(event -> actions.add("edit")),
                header.addDeleteDeckClickListener(event -> actions.add("delete")),
                header.addAddCardClickListener(event -> actions.add("add")));
    }

    private Button button(final String key) {
        return buttons(key).getFirst();
    }

    private List<Button> buttons(final String key) {
        return ComponentTree.findAll(header, Button.class).stream()
                .filter(candidate -> header.getTranslation(key).equals(candidate.getText()))
                .toList();
    }

    private List<MenuItem> mobileItems() {
        final MenuButton menu = ComponentTree.findAll(header, MenuButton.class).getFirst();
        assertThat(menu.getElement().getAttribute("aria-label"))
                .isEqualTo(header.getTranslation(DeckConstants.MENU_ACTIONS_ARIA_LABEL));
        // The Vaadin overlay is not a child of its trigger. Locate the real menu, not private callbacks.
        final ContextMenu contextMenu = (ContextMenu) ReflectionTestUtils.getField(menu, "contextMenu");
        return contextMenu.getItems();
    }
}
