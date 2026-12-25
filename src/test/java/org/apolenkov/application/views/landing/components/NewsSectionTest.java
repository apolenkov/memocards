package org.apolenkov.application.views.landing.components;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Paragraph;
import java.time.LocalDateTime;
import java.util.List;
import org.apolenkov.application.domain.usecase.NewsUseCase;
import org.apolenkov.application.model.News;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.landing.constants.LandingConstants;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Landing news section")
class NewsSectionTest {

    private final NewsUseCase newsUseCase = mock(NewsUseCase.class);

    @Test
    @DisplayName("The section keeps its panel and title even without news")
    void keepsPanelAndTitleWithoutNews() {
        when(newsUseCase.getAllNews()).thenReturn(List.of());
        final NewsSection section = new NewsSection(newsUseCase);

        assertThat(section.getContent().hasClassName(LandingConstants.SURFACE_PANEL_CLASS))
                .isTrue();
        assertThat(section.getContent().hasClassName(LandingConstants.LANDING_NEWS_SECTION_CLASS))
                .isTrue();
        assertThat(ComponentTree.findAll(section, H3.class))
                .filteredOn(h3 -> h3.hasClassName(LandingConstants.LANDING_NEWS_TITLE_CLASS))
                .extracting(H3::getText)
                .containsExactly(section.getTranslation(LandingConstants.LANDING_NEWS_KEY));
        assertThat(ComponentTree.findAll(section, Div.class))
                .filteredOn(div -> div.hasClassName(LandingConstants.LANDING_NEWS_LIST_CLASS))
                .hasSize(1);
        assertThat(cards(section)).isEmpty();
    }

    @Test
    @DisplayName("Every news item becomes a card in the service order")
    void rendersCardsInServiceOrder() {
        when(newsUseCase.getAllNews())
                .thenReturn(List.of(
                        new News(1L, "Release", "New practice mode", "Ann", LocalDateTime.of(2026, 1, 1, 12, 0)),
                        new News(2L, "Fixes", "Timer fixed", "Bob", LocalDateTime.of(2026, 1, 2, 12, 0))));

        final NewsSection section = new NewsSection(newsUseCase);

        assertThat(cards(section)).hasSize(2);
        assertThat(ComponentTree.findAll(section, H3.class).stream()
                        .filter(h3 -> h3.hasClassName(LandingConstants.LANDING_NEWS_CARD_TITLE_CLASS))
                        .map(H3::getText)
                        .toList())
                .containsExactly("Release", "Fixes");
        assertThat(ComponentTree.findAll(section, Paragraph.class).stream()
                        .filter(paragraph -> paragraph.hasClassName(LandingConstants.LANDING_NEWS_CARD_CONTENT_CLASS))
                        .map(Paragraph::getText)
                        .toList())
                .containsExactly("New practice mode", "Timer fixed");
    }

    @Test
    @DisplayName("Every card is a surface card closed by an accent strip")
    void cardsAreSurfaceCardsWithAccent() {
        when(newsUseCase.getAllNews())
                .thenReturn(List.of(
                        new News(1L, "Release", "New practice mode", "Ann", LocalDateTime.of(2026, 1, 1, 12, 0))));

        final NewsSection section = new NewsSection(newsUseCase);

        assertThat(cards(section))
                .singleElement()
                .satisfies(card -> assertThat(card.hasClassName(LandingConstants.SURFACE_CARD_CLASS))
                        .isTrue());
        assertThat(ComponentTree.findAll(section, Div.class))
                .filteredOn(div -> div.hasClassName(LandingConstants.LANDING_NEWS_CARD_ACCENT_CLASS))
                .hasSize(1);
    }

    private static List<Div> cards(final NewsSection section) {
        return ComponentTree.findAll(section, Div.class).stream()
                .filter(div -> div.hasClassName(LandingConstants.LANDING_NEWS_CARD_CLASS))
                .toList();
    }
}
