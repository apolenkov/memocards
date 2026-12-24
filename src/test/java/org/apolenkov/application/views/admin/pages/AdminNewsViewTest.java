package org.apolenkov.application.views.admin.pages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.AfterNavigationEvent;
import java.time.LocalDateTime;
import java.util.List;
import org.apolenkov.application.config.ui.UIConfig;
import org.apolenkov.application.domain.usecase.NewsUseCase;
import org.apolenkov.application.model.News;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.admin.constants.AdminConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("AdminNewsView news list")
class AdminNewsViewTest {

    private final NewsUseCase newsService = mock(NewsUseCase.class);
    private final AdminNewsView view =
            new AdminNewsView(newsService, new UIConfig(new UIConfig.Search(300), new UIConfig.Pagination(20)));

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.invokeMethod(view, "init");
    }

    @Test
    @DisplayName("Navigation loads every news article as a card")
    void navigationLoadsNews() {
        when(newsService.getAllNews()).thenReturn(List.of(news(1L, "Release notes"), news(2L, "Weekly digest")));

        view.afterNavigation(mock(AfterNavigationEvent.class));

        verify(newsService).getAllNews();
        assertThat(cardTitles()).containsExactly("Release notes", "Weekly digest");
    }

    @Test
    @DisplayName("Without news the list shows a message instead of cards")
    void emptyListShowsMessage() {
        when(newsService.getAllNews()).thenReturn(List.of());

        view.afterNavigation(mock(AfterNavigationEvent.class));

        assertThat(ComponentTree.findAll(view, Span.class))
                .anyMatch(span -> span.hasClassName(AdminConstants.ADMIN_CONTENT_EMPTY_MESSAGE_CLASS));
        assertThat(cardTitles()).isEmpty();
    }

    @Test
    @DisplayName("The toolbar filters the articles by title ignoring case")
    void searchFiltersByTitle() {
        when(newsService.getAllNews()).thenReturn(List.of(news(1L, "Release notes"), news(2L, "Weekly digest")));
        view.afterNavigation(mock(AfterNavigationEvent.class));

        ComponentTree.findAll(view, TextField.class).getFirst().setValue("RELEASE");

        assertThat(cardTitles()).containsExactly("Release notes");
    }

    private List<String> cardTitles() {
        return ComponentTree.findAll(view, H3.class).stream()
                .filter(h3 -> h3.hasClassName(AdminConstants.NEWS_CARD_TITLE_CLASS))
                .map(H3::getText)
                .toList();
    }

    private static News news(final long newsId, final String title) {
        return new News(newsId, title, "Body of " + title, "Ann", LocalDateTime.of(2026, 1, 1, 12, 0));
    }
}
