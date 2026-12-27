package org.apolenkov.application.views.deck.components.grid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.value.ValueChangeMode;
import com.vaadin.flow.shared.Registration;
import java.util.ArrayList;
import java.util.List;
import org.apolenkov.application.model.FilterOption;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.deck.constants.DeckConstants;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Card search controls")
class DeckSearchControlsTest {

    private final DeckSearchControls controls = new DeckSearchControls(200);

    @Test
    @DisplayName("Typing and clearing search produces the entered value and the normalized query")
    void searchAndClear() {
        final List<String> values = new ArrayList<>();
        controls.setSearchCallback(values::add);
        final TextField search =
                ComponentTree.findAll(controls, TextField.class).getFirst();
        assertThat(search.getPlaceholder()).isEqualTo(controls.getTranslation(DeckConstants.DECK_SEARCH_CARDS));
        assertThat(search.isClearButtonVisible()).isTrue();
        assertThat(search.getValueChangeMode()).isEqualTo(ValueChangeMode.TIMEOUT);
        assertThat(search.getValueChangeTimeout()).isEqualTo(200);
        assertThat(controls.getSearchQuery()).isEmpty();

        search.setValue("  BIRD  ");
        assertThat(controls.getSearchQuery()).isEqualTo("bird");
        search.clear();

        assertThat(values).containsExactly("  BIRD  ", "");
        assertThat(controls.getSearchQuery()).isEmpty();
    }

    @Test
    @DisplayName("Known and all-card filters are offered; clearing or removing the listener is harmless")
    void filters() {
        final ComboBox<FilterOption> combo = ComponentTree.findAll(controls, DeckToolbarFilter.class)
                .getFirst()
                .getContent();
        assertThat(combo.getValue()).isEqualTo(FilterOption.UNKNOWN_ONLY);
        final List<FilterOption> values = new ArrayList<>();
        final Registration listener = controls.addFilterChangeListener(values::add);

        combo.setValue(FilterOption.KNOWN_ONLY);
        combo.setValue(FilterOption.ALL);
        combo.clear();
        listener.remove();
        combo.setValue(FilterOption.UNKNOWN_ONLY);

        assertThat(values).containsExactly(FilterOption.KNOWN_ONLY, FilterOption.ALL);
    }

    @Test
    @DisplayName("Search without a callback works and stops dispatching once detached")
    void detachedSearch() {
        final TextField search =
                ComponentTree.findAll(controls, TextField.class).getFirst();
        search.setValue("Initial");
        final List<String> values = new ArrayList<>();
        controls.setSearchCallback(values::add);
        search.setValue("Before");
        controls.onDetach(mock(DetachEvent.class));
        search.setValue("After");

        assertThat(values).containsExactly("Before");
    }
}
