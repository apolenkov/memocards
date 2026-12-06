package org.apolenkov.application.views.practice.pages;

import static org.assertj.core.api.Assertions.assertThat;

import com.vaadin.flow.router.QueryParameters;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("PracticeMode Tests")
class PracticeModeTest {

    @Test
    @DisplayName("Should choose the due mode for the value due")
    void shouldChooseDueModeForDueValue() {
        assertThat(PracticeMode.fromParameter("due")).isEqualTo(PracticeMode.DUE);
    }

    @Test
    @DisplayName("Should choose the default mode when there is no parameter")
    void shouldChooseDefaultModeForNull() {
        assertThat(PracticeMode.fromParameter(null)).isEqualTo(PracticeMode.DEFAULT);
    }

    @Test
    @DisplayName("Should choose the default mode for an empty value")
    void shouldChooseDefaultModeForEmptyValue() {
        assertThat(PracticeMode.fromParameter("")).isEqualTo(PracticeMode.DEFAULT);
    }

    @Test
    @DisplayName("Should read the mode from the query parameters of the route")
    void shouldReadModeFromQuery() {
        assertThat(PracticeMode.fromQuery(QueryParameters.of("mode", "due"))).isEqualTo(PracticeMode.DUE);
        assertThat(PracticeMode.fromQuery(QueryParameters.of("mode", "other"))).isEqualTo(PracticeMode.DEFAULT);
        assertThat(PracticeMode.fromQuery(QueryParameters.empty())).isEqualTo(PracticeMode.DEFAULT);
        assertThat(PracticeMode.fromQuery(QueryParameters.of("page", "due"))).isEqualTo(PracticeMode.DEFAULT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"random", "default", "DUE", " due", "due ", "due,due"})
    @DisplayName("Should choose the default mode for any other value")
    void shouldChooseDefaultModeForOtherValue(final String value) {
        assertThat(PracticeMode.fromParameter(value)).isEqualTo(PracticeMode.DEFAULT);
    }
}
