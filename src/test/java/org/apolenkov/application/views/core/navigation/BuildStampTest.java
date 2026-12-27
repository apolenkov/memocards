package org.apolenkov.application.views.core.navigation;

import static org.assertj.core.api.Assertions.assertThat;

import com.vaadin.flow.component.html.Span;
import java.util.Locale;
import java.util.Properties;
import org.apolenkov.application.testsupport.TestUi;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("Build identity shown on screen")
class BuildStampTest {

    private TestUi screen;

    @BeforeEach
    void setUp() {
        screen = new TestUi();
    }

    @AfterEach
    void tearDown() {
        screen.close();
    }

    @ParameterizedTest
    @CsvSource(
            value = {
                "clean|Build abcdef0 · 28 Dec 2026, 12:34 UTC",
                "dirty|Build abcdef0 · 28 Dec 2026, 12:34 UTC (modified)"
            },
            delimiter = '|')
    void showsBuild(final String state, final String expected) {
        final BuildStamp stamp = screen.show(new BuildStamp(metadata(state), false));
        assertThat(stamp.getText()).isEqualTo(expected);
    }

    @Test
    void compactLabelKeepsTheFullIdentityInATooltip() {
        final BuildStamp stamp = screen.show(new BuildStamp(metadata("dirty"), true));
        assertThat(stamp.getElement().getAttribute("title"))
                .isEqualTo("Build abcdef0 · 28 Dec 2026, 12:34 UTC (modified)");
        assertThat(stamp.getChildren().map(Span.class::cast).map(Span::getText))
                .containsExactly("Build abcdef0 · 28 Dec 2026, 12:34 UTC (modified)", "Build abcdef0 (modified)");
    }

    @Test
    void missingMetadataDoesNotImplyACleanBuild() {
        final BuildStamp stamp = screen.show(new BuildStamp(new Properties(), false));
        assertThat(stamp.getText()).isEqualTo("Build unknown");
    }

    @Test
    void followsTheApplicationLanguage() {
        final BuildStamp stamp = screen.show(new BuildStamp(metadata("clean"), false));
        stamp.getUI().orElseThrow().setLocale(Locale.forLanguageTag("es"));
        assertThat(stamp.getText()).startsWith("Compilación abcdef0 ·");
    }

    private static Properties metadata(final String state) {
        final Properties data = new Properties();
        data.setProperty("sha", "abcdef0");
        data.setProperty("builtAt", "2026-12-28T12:34:00Z");
        data.setProperty("state", state);
        return data;
    }
}
